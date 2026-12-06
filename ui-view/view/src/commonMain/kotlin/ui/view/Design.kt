package ui.view

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject

/** How often a held bundle is asked about again while someone draws with it. */
public const val DESIGN_EVERY_MILLIS: Long = 60_000L

/** What a surface knows of the app's design: the [bundle], or that it couldn't be read. */
public data class DesignState(val bundle: Bundle? = null, val failed: Boolean = false)

/** One answer of an app's `…/design/bundle`: its status, the body as sent, and its ETag. */
public data class BundleAnswer(val status: Int, val body: String, val etag: String?)

/** Where a keeper keeps the last bundle it read across launches, as one string. */
public interface BundleShelf {
    public fun load(): String?

    public fun save(value: String)
}

/**
 * An app's design bundle, the one source of how its surfaces and views look, kept and revalidated
 * with its ETag: on the first [open], every minute while a surface is open, and when a view names
 * a design version the held one isn't ([seen]). A failed read (a throw, design can't be read now,
 * no network) says so; a bundle already held stays held meanwhile.
 *
 * With a [shelf], each bundle read is saved there (the body as the service sent it, with its
 * ETag), and the saved one is held from the first [restore] on: offline, a device draws with the
 * last design it read, never another look.
 */
public class DesignKeeper(
    private val read: suspend (etag: String?) -> BundleAnswer,
    private val scope: CoroutineScope,
    private val every: Long = DESIGN_EVERY_MILLIS,
    private val shelf: BundleShelf? = null,
) {
    private val held = MutableStateFlow(DesignState())
    private val mutex = Mutex()
    private var etag: String? = null
    private var restored = false
    private var asked: String? = null
    private var users = 0
    private var ticking: Job? = null

    /** What is known now. */
    public val state: StateFlow<DesignState> = held.asStateFlow()

    /** A surface draws with the design: it is read now, then every minute until the last one goes. */
    public fun open() {
        users += 1
        if (users == 1) {
            ticking =
                scope.launch {
                    while (isActive) {
                        refresh()
                        delay(every)
                    }
                }
        }
    }

    public fun close() {
        if (users == 0) return
        users -= 1
        if (users == 0) {
            ticking?.cancel()
            ticking = null
        }
    }

    /** A view drawn from [version]: a different one than held means the design moved. Each is asked about once. */
    public fun seen(version: String?) {
        if (version == null || version == held.value.bundle?.version || version == asked) return
        asked = version
        scope.launch { refresh() }
    }

    /** Holds the saved bundle, once, when nothing was read yet. Done before every read. */
    public fun restore() {
        if (restored) return
        restored = true
        val saved = runCatching { shelf?.load() }.getOrNull() ?: return
        if (held.value.bundle != null) return
        runCatching {
            val j = ViewJson.parseToJsonElement(saved).jsonObject
            val bundle = ViewJson.decodeFromJsonElement(Bundle.serializer(), j["bundle"] as JsonObject)
            if (bundle.usable) {
                etag = (j["etag"] as? JsonPrimitive)?.contentOrNull
                held.value = held.value.copy(bundle = bundle)
            }
        }
    }

    /** Asks again (one read at a time), with the held ETag. Never throws. */
    public suspend fun refresh() {
        mutex.withLock {
            restore()
            val got = runCatching { read(etag) }.getOrNull()
            val bundle = got?.takeIf { it.status in OK }?.let { runCatching { Bundle.parse(it.body) }.getOrNull() }
            held.value =
                when {
                    got?.status == NOT_MODIFIED && held.value.bundle != null -> held.value.copy(failed = false)

                    got != null && bundle != null && bundle.usable -> {
                        etag = got.etag
                        shelve(got)
                        DesignState(bundle, failed = false)
                    }

                    else -> held.value.copy(failed = true)
                }
        }
    }

    private fun shelve(got: BundleAnswer) {
        // The body goes in as the service sent it, byte for byte.
        val tag = (got.etag?.let(::JsonPrimitive) ?: JsonNull).toString()
        runCatching { shelf?.save("""{"etag":$tag,"bundle":${got.body}}""") } // no storage (or full): offline has nothing to draw with
    }

    private companion object {
        const val NOT_MODIFIED = 304
        val OK = 200..299
    }
}
