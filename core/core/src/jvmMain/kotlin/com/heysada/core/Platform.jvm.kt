package com.heysada.core

import java.security.SecureRandom
import java.util.prefs.Preferences

private val random = SecureRandom()

internal actual fun secureRandomBytes(count: Int): ByteArray = ByteArray(count).also(random::nextBytes)

public actual fun osName(): String {
    val name = System.getProperty("os.name").orEmpty().lowercase()
    return when {
        name.startsWith("mac") -> "macos"
        name.startsWith("windows") -> "windows"
        else -> "linux"
    }
}

internal actual fun osVersion(): String? = System.getProperty("os.version")

/** The desktop JVM's store: the user's `java.util.prefs` node at [path]. */
public class PreferencesStore(
    path: String,
) : KeyValueStore {
    private val node = Preferences.userRoot().node(path)

    override suspend fun get(key: String): String? = node.get(key, null)

    override suspend fun set(
        key: String,
        value: String,
    ) {
        node.put(key, value)
        node.flush()
    }

    override suspend fun remove(key: String) {
        node.remove(key)
        node.flush()
    }
}
