package com.heysada.rafiq

import androidx.compose.ui.window.ComposeUIViewController
import com.heysada.rafiq.chat.ChatSession
import com.heysada.rafiq.chat.ChatState
import com.heysada.rafiq.chat.ClientCaller
import com.heysada.rafiq.chat.ClientResponse
import com.heysada.rafiq.chat.ClientTool
import com.heysada.rafiq.model.ClientRequest
import com.heysada.rafiq.model.RafiqJson
import com.heysada.rafiq.ui.RafiqChatScreen
import com.heysada.rafiq.ui.RafiqKnowledgeScreen
import com.heysada.rafiq.ui.RafiqSettingsScreen
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import platform.UIKit.UIViewController

// The SDK as Swift reaches it (sdk/rafiq/ios wraps this in SwiftUI). Kotlin's suspend lambdas and
// flows don't cross into Swift on their own, so each piece the host gives is a callback here, each
// JSON value a string, and the screens are UIViewControllers that host the same Compose screens as
// Android, drawn from the app's design.

/** Gives the session JWT: call [done] with it, or with null and why it failed. */
public fun interface SessionSource {
    public fun session(done: (token: String?, error: String?) -> Unit)
}

/** One of the app's client tools: its input as JSON, its result's text to [done]. */
public fun interface ToolRunner {
    public fun run(inputJson: String, done: (result: String?, error: String?) -> Unit)
}

/** A client connection's call, made by the host with its own session: [done] with its status and body. */
public fun interface HostCaller {
    public fun call(method: String, url: String, queryJson: String?, bodyJson: String?, done: (status: Int, body: String) -> Unit)
}

/** A client tool as Swift declares it: [parametersJson] is a JSON Schema object. */
public class AppleTool(public val description: String, public val parametersJson: String, public val runner: ToolRunner)

/** Starts the SDK for Swift: what [Rafiq.init] takes, as callbacks and JSON strings. */
public fun rafiqForApple(
    baseUrl: String,
    session: SessionSource,
    tools: Map<String, AppleTool>,
    hostCaller: HostCaller?,
    language: String?,
): Rafiq = Rafiq.init(
    baseUrl = baseUrl,
    session = {
        val token = CompletableDeferred<String>()
        session.session { t, e -> if (t != null) token.complete(t) else token.completeExceptionally(IllegalStateException(e ?: "no session")) }
        token.await()
    },
    clientCaller = hostCaller?.let(::callerOf),
    clientTools = tools.mapValues { (_, tool) -> toolOf(tool) },
    language = language,
)

/** Starts the SDK for Swift from the app's publishable key: a guest (kept in UserDefaults), or the
 * signed-in person when [userToken] gives the host's token (null: nobody is signed in). */
public fun rafiqForAppleWithKey(
    baseUrl: String,
    appKey: String,
    userToken: SessionSource?,
    tools: Map<String, AppleTool>,
    hostCaller: HostCaller?,
    language: String?,
): Rafiq = Rafiq.init(
    baseUrl = baseUrl,
    appKey = appKey,
    userToken = userToken?.let { source ->
        {
            val token = CompletableDeferred<String?>()
            source.session { t, _ -> token.complete(t) }
            token.await()
        }
    },
    guestStore = UserDefaultsGuestStore(),
    clientCaller = hostCaller?.let(::callerOf),
    clientTools = tools.mapValues { (_, tool) -> toolOf(tool) },
    language = language,
)

/** The device's guest, kept across launches in the app's UserDefaults. */
internal class UserDefaultsGuestStore : com.heysada.rafiq.net.GuestStore {
    private val defaults = platform.Foundation.NSUserDefaults.standardUserDefaults

    override suspend fun get(key: String): String? = defaults.stringForKey(key)

    override suspend fun set(key: String, value: String) {
        defaults.setObject(value, forKey = key)
    }
}

internal fun toolOf(tool: AppleTool): ClientTool = ClientTool(
    description = tool.description,
    parameters = RafiqJson.parseToJsonElement(tool.parametersJson).jsonObject,
) { input ->
    val out = CompletableDeferred<String>()
    tool.runner.run(RafiqJson.encodeToString(JsonObject.serializer(), input)) { r, e ->
        if (r != null) out.complete(r) else out.completeExceptionally(IllegalStateException(e ?: "the tool failed"))
    }
    out.await()
}

internal fun callerOf(host: HostCaller): ClientCaller = ClientCaller { request: ClientRequest ->
    val out = CompletableDeferred<ClientResponse>()
    host.call(request.method, request.url, request.query?.let(::text), request.body?.let(::text)) { status, body ->
        out.complete(ClientResponse(status, body))
    }
    out.await()
}

private fun text(value: JsonElement): String = RafiqJson.encodeToString(JsonElement.serializer(), value)

/** Follows [chat]'s state: [onChange] with each new one, on the main thread. Call the result to stop. */
public fun ChatSession.watch(onChange: (ChatState) -> Unit): () -> Unit {
    val job = kotlinx.coroutines.MainScope().launch { state.collect { onChange(it) } }
    return { job.cancel() }
}

/** The chat screen ([RafiqChatScreen]) in a view controller; [chatId] null opens the chat list's newest. */
public fun rafiqChatViewController(rafiq: Rafiq, chatId: String?, onClose: (() -> Unit)?): UIViewController =
    ComposeUIViewController(configure = { enforceStrictPlistSanityCheck = false }) {
        RafiqChatScreen(rafiq, chatId = chatId, onClose = onClose)
    }

/** The knowledge screen in a view controller. */
public fun rafiqKnowledgeViewController(rafiq: Rafiq, onClose: (() -> Unit)?): UIViewController =
    ComposeUIViewController(configure = { enforceStrictPlistSanityCheck = false }) {
        RafiqKnowledgeScreen(rafiq, onClose = onClose)
    }

/** The settings screen in a view controller. */
public fun rafiqSettingsViewController(rafiq: Rafiq, onClose: (() -> Unit)?): UIViewController =
    ComposeUIViewController(configure = { enforceStrictPlistSanityCheck = false }) {
        RafiqSettingsScreen(rafiq, onClose = onClose)
    }
