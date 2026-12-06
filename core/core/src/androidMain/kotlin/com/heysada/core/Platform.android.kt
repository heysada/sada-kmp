package com.heysada.core

import android.content.Context
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.security.SecureRandom

private val random = SecureRandom()

internal actual fun secureRandomBytes(count: Int): ByteArray = ByteArray(count).also(random::nextBytes)

public actual fun osName(): String = "android"

internal actual fun osVersion(): String? = Build.VERSION.RELEASE

/**
 * Android's store: the app's private SharedPreferences file [name]. The host passes its
 * application context once; the SDK keeps no other reference to it.
 */
public class SharedPreferencesStore(
    context: Context,
    name: String,
) : KeyValueStore {
    private val prefs = context.applicationContext.getSharedPreferences(name, Context.MODE_PRIVATE)

    override suspend fun get(key: String): String? = withContext(Dispatchers.IO) { prefs.getString(key, null) }

    override suspend fun set(
        key: String,
        value: String,
    ) {
        withContext(Dispatchers.IO) { prefs.edit().putString(key, value).apply() }
    }

    override suspend fun remove(key: String) {
        withContext(Dispatchers.IO) { prefs.edit().remove(key).apply() }
    }
}
