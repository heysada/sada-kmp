package com.heysada.rafiq

import com.heysada.rafiq.chat.AppTool
import com.heysada.rafiq.chat.ChatListSession
import com.heysada.rafiq.chat.ChatSession
import com.heysada.rafiq.chat.ClientCaller
import com.heysada.rafiq.chat.ClientCalls
import com.heysada.rafiq.chat.ClientTool
import com.heysada.rafiq.model.AppInfo
import com.heysada.rafiq.net.GuestStore
import com.heysada.rafiq.net.Http
import com.heysada.rafiq.net.KeySession
import com.heysada.rafiq.net.MemoryGuestStore
import com.heysada.rafiq.net.RafiqApi
import com.heysada.rafiq.net.SessionTokens
import com.heysada.rafiq.net.hostAppId
import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.plugins.HttpTimeout
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import ui.view.DesignKeeper

/**
 * The SDK in a host app: one per signed-in person.
 *
 * ```
 * val rafiq = Rafiq.init(
 *     baseUrl = "https://assistant.example.com",
 *     appKey = "pk_…",                               // the app's key, from the Install screen
 *     userToken = { myBackend.rafiqToken() },        // optional: the signed-in person
 *     clientCaller = KtorClientCaller("https://api.example.com") { mapOf("Authorization" to myToken()) },
 *     clientTools = mapOf(
 *         "open_screen" to ClientTool("Opens one of the app's screens", screenSchema) { input -> navigate(input); "opened" },
 *     ),
 * )
 * ```
 *
 * The screens ([com.heysada.rafiq.ui.RafiqChatScreen] and its siblings) take it; so does code that
 * wants the same functions without a screen ([api], [chat]).
 */
public class Rafiq private constructor(
    public val baseUrl: String,
    internal val client: HttpClient,
    tokens: SessionTokens,
    clientCaller: ClientCaller?,
    tools: Map<String, AppTool>,
    clientTools: Map<String, ClientTool>,
    /** The language the screens speak (`en`, `ar`); null: the client's setting, else the app's locale. */
    public val language: String?,
) {
    internal val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val calls = ClientCalls(clientCaller, tools, clientTools)
    private val appMutex = Mutex()
    private val appFlow = MutableStateFlow<AppInfo?>(null)

    /** Every route, for a host that draws its own screens or sets things from code. */
    public val api: RafiqApi = RafiqApi(Http(client, baseUrl, tokens))

    /** The app's design (ADR 031): the one source of the screens' look and every part's view. */
    public val design: DesignKeeper = DesignKeeper(api::designBundle, scope)

    /** The app's look and who the session is, once read. */
    public val app: StateFlow<AppInfo?> = appFlow.asStateFlow()

    /** Reads the app (once; [refresh] reads it again). */
    public suspend fun loadApp(refresh: Boolean = false): AppInfo = appMutex.withLock {
        appFlow.value?.takeUnless { refresh } ?: api.app().also { appFlow.value = it }
    }

    /** One chat, live once it is started. Close it when its screen goes. */
    public fun chat(chatId: String): ChatSession = ChatSession(
        chatId = chatId,
        api = api,
        calls = calls,
        viewer = { runCatching { loadApp().subject }.getOrNull() },
        scope = scope,
    )

    /** The viewer's chat list, live once it is started. Close it when its screen goes. */
    public fun chatList(): ChatListSession = ChatListSession(
        api = api,
        viewer = { runCatching { loadApp().subject }.getOrNull() },
        scope = scope,
    )

    /** Ends every chat this instance follows and closes its HTTP client. */
    public fun close() {
        scope.cancel()
        client.close()
    }

    public companion object {
        /**
         * @param baseUrl where the assistant's API is.
         * @param appKey the app's publishable key (`pk_…`, from the panel's Install screen). On its
         * own it starts a guest's session (the guest kept in [guestStore]); with [userToken], the
         * signed-in person's.
         * @param userToken the signed-in person's token from your server (signed with the app's
         * identity secret), or null while nobody is signed in.
         * @param appId this app's own id (Android application id, iOS bundle id), sent as
         * `X-App-Id`: a live app's key works only in the apps it lists. Left out: the bundle
         * id on iOS; pass `BuildConfig.APPLICATION_ID` on Android.
         * @param guestStore where the guest is kept between launches; this run only when left out.
         * @param session advanced, instead of [appKey]: the session JWT your backend mints
         * (`POST /v1/sessions` with its secret). It is asked again, once, whenever the server
         * refuses the token.
         * @param clientCaller makes the client connection's calls in your app, with your own
         * session. Without one such a call answers the run with an error.
         * @param tools handlers of calls the server names (tools set up for the app in the console),
         * by name.
         * @param clientTools client tools, by name: declared with every message to the AI, so the
         * model may call them, and run here on the person's device.
         * @param language `en` or `ar` to fix the screens' language; null follows the client's
         * setting, then the app's locale.
         * @param engine the Ktor engine; null: the platform's (OkHttp, Darwin).
         */
        public fun init(
            baseUrl: String,
            appKey: String? = null,
            userToken: (suspend () -> String?)? = null,
            appId: String? = hostAppId(),
            guestStore: GuestStore = MemoryGuestStore(),
            session: (suspend () -> String)? = null,
            clientCaller: ClientCaller? = null,
            tools: Map<String, AppTool> = emptyMap(),
            language: String? = null,
            clientTools: Map<String, ClientTool> = emptyMap(),
            engine: HttpClientEngine? = null,
        ): Rafiq {
            val configure: HttpClientConfig<*>.() -> Unit = {
                expectSuccess = false
                install(HttpTimeout) {
                    requestTimeoutMillis = REQUEST_MILLIS
                    connectTimeoutMillis = CONNECT_MILLIS
                }
            }
            require(session != null || appKey != null) { "Rafiq.init needs an appKey or a session" }
            val client = if (engine != null) HttpClient(engine, configure) else HttpClient(configure)
            val source = session
                ?: KeySession(client, baseUrl, requireNotNull(appKey), userToken, appId, guestStore)::mint
            return Rafiq(baseUrl.trimEnd('/'), client, SessionTokens(source), clientCaller, tools, clientTools, language)
        }

        private const val REQUEST_MILLIS = 60_000L
        private const val CONNECT_MILLIS = 20_000L
    }
}
