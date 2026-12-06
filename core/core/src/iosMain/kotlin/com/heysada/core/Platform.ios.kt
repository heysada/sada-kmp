package com.heysada.core

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import platform.Foundation.NSUserDefaults
import platform.Security.SecRandomCopyBytes
import platform.Security.errSecSuccess
import platform.Security.kSecRandomDefault
import platform.UIKit.UIDevice

@OptIn(ExperimentalForeignApi::class)
internal actual fun secureRandomBytes(count: Int): ByteArray {
    val bytes = ByteArray(count)
    if (count == 0) return bytes
    val status = bytes.usePinned { SecRandomCopyBytes(kSecRandomDefault, count.toULong(), it.addressOf(0)) }
    check(status == errSecSuccess) { "SecRandomCopyBytes failed: $status" }
    return bytes
}

public actual fun osName(): String = "ios"

internal actual fun osVersion(): String? = UIDevice.currentDevice.systemVersion

/** iOS's store: the standard user defaults, or the suite [suiteName] (an app group's, say). */
public class UserDefaultsStore(
    suiteName: String? = null,
) : KeyValueStore {
    private val defaults = suiteName?.let { NSUserDefaults(suiteName = it) } ?: NSUserDefaults.standardUserDefaults

    override suspend fun get(key: String): String? = defaults.stringForKey(key)

    override suspend fun set(
        key: String,
        value: String,
    ) {
        defaults.setObject(value, forKey = key)
    }

    override suspend fun remove(key: String) {
        defaults.removeObjectForKey(key)
    }
}
