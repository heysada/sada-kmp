package com.heysada.core

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlin.native.HiddenFromObjC
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Instant

// What waits on the device for the service: bounded by count, age and size, oldest first, in one
// store key. Every read and write goes through one lock, so a push during a flush is never lost.

/** What a full queue does with one more item: refuse it, or drop the oldest to make room. */
public enum class WhenFull { REFUSE, DROP_OLDEST }

/** What became of a batch: [SENT] and [DROPPED] leave the queue; [LATER] keeps it and stops. */
public enum class Delivery { SENT, LATER, DROPPED }

public class BoundedQueue(
    public val store: KeyValueStore,
    public val key: String,
    public val maxItems: Int,
    public val maxAge: Duration,
    /** An item larger than this, encoded, is never queued. */
    public val maxBytes: Int = DEFAULT_MAX_BYTES,
    public val whenFull: WhenFull = WhenFull.REFUSE,
) {
    private val lock = Mutex()

    /** One flush at a time: a second waits for the one running, then sends what is left. */
    private val flushes = Mutex()

    private class Entry(
        val id: String,
        val item: JsonObject,
        val at: Instant,
    )

    // Unreadable (or no storage at all): nothing to send.
    private suspend fun read(now: Instant): MutableList<Entry> =
        orNull {
            val raw = store.get(key) ?: "[]"
            (CoreJson.parseToJsonElement(raw) as JsonArray)
                .map {
                    val e = it.jsonObject
                    Entry(
                        e.getValue("id").jsonPrimitive.content,
                        e.getValue("item").jsonObject,
                        Instant.fromEpochMilliseconds(e.getValue("at").jsonPrimitive.long),
                    )
                }.filter { now - it.at < maxAge }
                .toMutableList()
        } ?: mutableListOf()

    // False: blocked or full.
    private suspend fun write(entries: List<Entry>): Boolean =
        orNull {
            if (entries.isEmpty()) {
                store.remove(key)
            } else {
                val json =
                    JsonArray(
                        entries.map {
                            buildJsonObject {
                                put("id", JsonPrimitive(it.id))
                                put("item", it.item)
                                put("at", JsonPrimitive(it.at.toEpochMilliseconds()))
                            }
                        },
                    )
                store.set(key, json.toString())
            }
            true
        } ?: false

    /** The queued items, oldest first. */
    @HiddenFromObjC // JSON items are the SDKs' plumbing: a JsonObject (a Map) can't cross into Swift.
    public suspend fun load(now: Instant = Clock.System.now()): List<JsonObject> = lock.withLock { read(now).map { it.item } }

    /**
     * Queue [item] for later. False when it is too big, the queue is full and refuses, or the store
     * can't be written.
     */
    @HiddenFromObjC
    public suspend fun push(
        item: JsonObject,
        now: Instant = Clock.System.now(),
    ): Boolean =
        lock.withLock {
            if (item.toString().encodeToByteArray().size > maxBytes) return@withLock false
            val entries = read(now)
            if (entries.size >= maxItems) {
                if (whenFull == WhenFull.REFUSE) return@withLock false
                repeat(entries.size - maxItems + 1) { entries.removeAt(0) }
            }
            write(entries + Entry(randomHex(ENTRY_ID_BYTES), item, now))
        }

    /** How many items wait (after those past their age). */
    public suspend fun size(now: Instant = Clock.System.now()): Int = lock.withLock { read(now).size }

    /** Forget everything queued (an opt-out: nothing collected before it leaves the device). */
    public suspend fun clear() {
        lock.withLock { write(emptyList()) }
    }

    /**
     * Send what's queued, oldest first, [batch] items at a time, until [send] says [Delivery.LATER]
     * or nothing is left. Returns how many items were sent. A flush asked for while one runs waits
     * for it and then sends what is left, so when it returns everything pushed before it was asked
     * for has been sent, or its own [send] said [Delivery.LATER]: a caller can trust "not later"
     * to mean delivered.
     */
    @HiddenFromObjC
    public suspend fun flush(
        batch: Int = 1,
        now: Instant = Clock.System.now(),
        send: suspend (List<JsonObject>) -> Delivery,
    ): Int =
        flushes.withLock {
            var sent = 0
            var pending: List<Entry> =
                lock.withLock {
                    read(now).also { write(it) } // drops what aged out
                }
            while (pending.isNotEmpty()) {
                val chunk = pending.take(batch)
                // A send that throws keeps everything, as a "later" does.
                val outcome = orNull { send(chunk.map { it.item }) } ?: Delivery.LATER
                if (outcome == Delivery.LATER) break
                if (outcome == Delivery.SENT) sent += chunk.size
                val ids = chunk.map { it.id }.toSet()
                lock.withLock { write(read(now).filter { it.id !in ids }) }
                pending = pending.drop(chunk.size)
            }
            sent
        }

    public companion object {
        public const val DEFAULT_MAX_BYTES: Int = 64 * 1024
        private const val ENTRY_ID_BYTES = 8
    }
}
