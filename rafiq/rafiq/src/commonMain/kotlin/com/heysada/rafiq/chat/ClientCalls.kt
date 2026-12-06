package com.heysada.rafiq.chat

import com.heysada.rafiq.model.ClientCall
import com.heysada.rafiq.model.ClientRequest
import com.heysada.rafiq.model.RafiqJson
import com.heysada.rafiq.model.Run
import com.heysada.rafiq.model.RunStatus
import com.heysada.rafiq.model.ToolDeclaration
import com.heysada.rafiq.model.WaitingOn
import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.content.TextContent
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** The host API's answer to a client call. */
public data class ClientResponse(val status: Int, val body: String)

/**
 * Makes a client connection's call inside the host app, with the host's own HTTP client and
 * session. The SDK never sees the host's credentials: it hands over the request and takes the
 * answer's body back.
 */
public fun interface ClientCaller {
    public suspend fun call(request: ClientRequest): ClientResponse
}

/** One of the app's own tools: it takes the call's input and gives the result's text. */
public typealias AppTool = suspend (JsonObject) -> String

/**
 * A client tool: offered to the model with every message to the AI (by its name in
 * `clientTools`), run by [run] on the person's device when the run calls it.
 *
 * @param description what it does, for the model (1000 characters at most).
 * @param parameters a JSON Schema object of its input.
 */
public class ClientTool(
    public val description: String,
    public val parameters: JsonObject = JsonObject(mapOf("type" to JsonPrimitive("object"), "properties" to JsonObject(emptyMap()))),
    public val run: AppTool,
)

/**
 * A [ClientCaller] on Ktor: the call goes to [hostApiBase] with the headers [headers] gives (the
 * host's own session). A request is only ever sent under [hostApiBase]: an address elsewhere is
 * refused, so the host's session never leaves its own API.
 */
public class KtorClientCaller(
    hostApiBase: String,
    private val headers: suspend () -> Map<String, String> = { emptyMap() },
    engine: HttpClientEngine? = null,
) : ClientCaller {
    private val base = hostApiBase.trimEnd('/')
    private val client = if (engine != null) HttpClient(engine) else HttpClient()

    override suspend fun call(request: ClientRequest): ClientResponse {
        val url = hostUrl(base, request.url)
        val sent = headers()
        val response = client.request(url) {
            method = HttpMethod.parse(request.method.uppercase())
            sent.forEach { (name, value) -> header(name, value) }
            request.query?.forEach { (key, value) -> if (value !is JsonNull) parameter(key, (value as? JsonPrimitive)?.content ?: value.toString()) }
            request.body?.takeIf { it !is JsonNull }?.let {
                setBody(TextContent(RafiqJson.encodeToString(JsonElement.serializer(), it), ContentType.Application.Json))
            }
        }
        return ClientResponse(response.status.value, response.bodyAsText())
    }

    public fun close() {
        client.close()
    }
}

/** [url] under [base], or an [IllegalArgumentException] when it points anywhere else. */
internal fun hostUrl(base: String, url: String): String {
    val path = url.substringBefore('?').substringBefore('#')
    require(path.split('/').none { it == ".." || it.equals("%2e%2e", ignoreCase = true) }) { "the call's address climbs out of the host API" }
    return when {
        "://" in path -> {
            require(url == base || url.startsWith("$base/") || url.startsWith("$base?")) { "the call's address is outside the host API" }
            url
        }

        url.startsWith("//") -> throw IllegalArgumentException("the call's address is outside the host API")

        url.startsWith("/") -> base + url

        else -> "$base/$url"
    }
}

/** What goes back to the run as the call's result. */
public data class ToolOutcome(val content: String, val isError: Boolean)

/**
 * Makes the calls a run hands the app. A run that waits on the client names one call: with a
 * `request` it is the host API's, made by [caller]; without one it is the app's own tool, found in
 * [tools] by name. Each call id is made once, whoever asks and however often the run is seen: the
 * id is taken before the call starts, and its result is kept so only the sending is repeated.
 */
public class ClientCalls(
    private val caller: ClientCaller?,
    private val tools: Map<String, AppTool>,
    private val clientTools: Map<String, ClientTool> = emptyMap(),
) {
    /** The client tools as a message to the AI declares them; null when there are none. */
    public val declared: List<ToolDeclaration>? =
        clientTools.map { (name, tool) -> ToolDeclaration(name, tool.description, tool.parameters) }.ifEmpty { null }

    private val mutex = Mutex()
    private val taken = HashSet<String>()
    private val results = HashMap<String, ToolOutcome>()
    private val delivered = HashSet<String>()
    private val delivering = HashSet<String>()

    /** The call [run] waits on, when it is this viewer's to make: only the person the run acts for makes it. */
    public fun pending(run: Run?, viewer: String?): ClientCall? {
        val waiting = run?.waiting ?: return null
        if (run.status != RunStatus.Waiting || waiting.on != WaitingOn.Client) return null
        if (viewer == null || run.startedBy != viewer) return null
        return waiting.clientCall
    }

    /**
     * Makes [call] unless it was made already, then hands its result to [deliver]. A result whose
     * delivery failed is handed over again the next time the same call is seen; the call itself is
     * not made again.
     */
    public suspend fun handle(call: ClientCall, deliver: suspend (ToolOutcome) -> Unit) {
        val id = call.id
        val first = mutex.withLock { taken.add(id).also { if (it) delivering.add(id) } }
        val outcome = if (first) {
            execute(call).also { made -> mutex.withLock { results[id] = made } }
        } else {
            // Handed over once at a time: a sighting while it is being sent leaves it to that send.
            mutex.withLock {
                results[id]?.takeIf { id !in delivered && id !in delivering }?.also { delivering.add(id) }
            } ?: return
        }
        try {
            deliver(outcome)
            mutex.withLock { delivered.add(id) }
        } finally {
            mutex.withLock { delivering.remove(id) }
        }
    }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun execute(call: ClientCall): ToolOutcome {
        val request = call.request
        return try {
            if (request != null) {
                caller?.call(request)?.let { ToolOutcome(it.body, it.status !in SUCCESS) }
                    ?: ToolOutcome("This app has no client caller for \"${call.name}\".", true)
            } else {
                (tools[call.name] ?: clientTools[call.name]?.run)?.let { ToolOutcome(it(call.input), false) }
                    ?: ToolOutcome("This app has no tool named \"${call.name}\".", true)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Whatever the host's code throws is the call's result: the run goes on and says so.
            ToolOutcome(e.message ?: "The call failed.", true)
        }
    }

    private companion object {
        val SUCCESS = 200..299
    }
}
