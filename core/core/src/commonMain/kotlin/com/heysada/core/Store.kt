package com.heysada.core

import kotlinx.coroutines.CancellationException
import kotlin.uuid.Uuid

/**
 * The little storage an SDK needs. On a device: `SharedPreferencesStore` (Android),
 * `UserDefaultsStore` (iOS), `PreferencesStore` (desktop JVM); tests pass a [MemoryStore].
 */
public interface KeyValueStore {
    public suspend fun get(key: String): String?

    public suspend fun set(
        key: String,
        value: String,
    )

    public suspend fun remove(key: String)
}

public class MemoryStore : KeyValueStore {
    public val data: MutableMap<String, String> = mutableMapOf()

    override suspend fun get(key: String): String? = data[key]

    override suspend fun set(
        key: String,
        value: String,
    ) {
        data[key] = value
    }

    override suspend fun remove(key: String) {
        data.remove(key)
    }
}

/** [count] bytes from the platform's secure generator. Never derived from a device property. */
internal expect fun secureRandomBytes(count: Int): ByteArray

/** [bytes] random bytes as hex. */
public fun randomHex(bytes: Int): String = secureRandomBytes(bytes).toHex()

/** A random (v4) UUID, from the platform's secure generator: an event's id, so a resend after a timeout counts once. */
public fun uuid4(): String = Uuid.random().toString()

private const val INSTALL_ID_BYTES = 16
private const val BYTE_MASK = 0xff
private const val HEX = 16

private fun ByteArray.toHex(): String = joinToString("") { (it.toInt() and BYTE_MASK).toString(HEX).padStart(2, '0') }

/**
 * A random id kept under [key], made on first use. With no storage every call shares `anonymous`,
 * which only tightens a rate limit.
 */
public suspend fun installId(
    store: KeyValueStore,
    key: String,
): String =
    orNull { store.get(key)?.takeIf { it.isNotEmpty() } ?: randomHex(INSTALL_ID_BYTES).also { store.set(key, it) } }
        ?: "anonymous"

/**
 * [body]'s value, or null when it throws: the core never throws to its host (no network, no
 * storage, a body it can't read are outcomes, not crashes). A cancellation is rethrown: that is the
 * caller's scope ending, not a failure of ours.
 */
@Suppress("TooGenericExceptionCaught", "SwallowedException")
internal inline fun <T> orNull(body: () -> T): T? =
    try {
        body()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }
