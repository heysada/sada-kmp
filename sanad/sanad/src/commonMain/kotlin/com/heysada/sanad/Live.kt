package com.heysada.sanad

import com.heysada.core.CoreJson
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.KSerializer
import kotlin.math.min

// The user's conversations as they happen: sanad-support's `GET /sdk/v1/events`. One feed for
// everything open (the launcher's badge, the messenger): it runs while anyone listens and stops when
// the last one leaves. It reconnects by itself with the last event id it saw as `Last-Event-ID`, so
// nothing is missed, and backs off while the service can't be reached. A refusal (a bad key, a 4xx)
// stops it: retrying won't help.

/** What the feed hears. */
public sealed class Live {
    public data class NewMessage(val message: Message) : Live()

    public data class Badge(val unread: Unread) : Live()

    public data class Typing(val mark: LiveMark) : Live()

    public data class Seen(val mark: LiveMark) : Live()

    public data class Status(val status: LiveStatus) : Live()
}

/** Turns one server-sent event into what it says, or null for one this SDK doesn't know (a newer server's). */
public fun parseLive(e: LiveEvent): Live? {
    fun <T> read(s: KSerializer<T>): T? = runCatching { CoreJson.decodeFromString(s, e.data) }.getOrNull()
    return when (e.event) {
        "message" -> read(Message.serializer())?.let(Live::NewMessage)
        "unread" -> read(Unread.serializer())?.let(Live::Badge)
        "typing" -> read(LiveMark.serializer())?.let(Live::Typing)
        "seen" -> read(LiveMark.serializer())?.let(Live::Seen)
        "status" -> read(LiveStatus.serializer())?.let(Live::Status)
        else -> null
    }
}

public class LiveFeed(
    private val open: suspend (lastEventId: String?, onEvent: (LiveEvent) -> Unit) -> StreamEnd,
    private val scope: CoroutineScope,
    private val pause: suspend (Long) -> Unit = { delay(it) },
) {
    private val heard = MutableSharedFlow<Live>(extraBufferCapacity = BUFFER)
    private var listeners = 0
    private var job: Job? = null

    /** The last event id seen: a message's time, or where a stream stood (its `unread`). */
    public var lastEventId: String? = null
        private set

    /** True once the service refused the stream: it stays stopped. */
    public var refused: Boolean = false
        private set

    public val events: SharedFlow<Live> = heard.asSharedFlow()

    /** One more listener: the feed runs while there is any. */
    public fun start() {
        listeners += 1
        if (listeners == 1 && !refused) job = scope.launch { run() }
    }

    public fun stop() {
        if (listeners == 0) return
        listeners -= 1
        if (listeners == 0) {
            job?.cancel()
            job = null
        }
    }

    private suspend fun run() {
        var failures = 0
        while (currentCoroutineContext().isActive) {
            var any = false
            val end =
                open(lastEventId) { e ->
                    any = true
                    e.id?.let { lastEventId = it }
                    parseLive(e)?.let { heard.tryEmit(it) }
                }
            if (end is StreamEnd.Refused) {
                refused = true
                log("live: refused (${end.status})")
                return
            }
            failures = if (any) 0 else failures + 1
            pause(if (failures == 0) RECONNECT_MS else min(MAX_BACKOFF_MS, BACKOFF_MS shl min(failures, MAX_SHIFT)))
        }
    }

    internal companion object {
        const val BUFFER = 64
        const val RECONNECT_MS = 1_000L
        const val BACKOFF_MS = 1_000L
        const val MAX_BACKOFF_MS = 30_000L
        const val MAX_SHIFT = 5
    }
}
