package com.heysada.core

// The runtime facts every SDK may send: the OS and its MAJOR version, and the device class. Never
// the model, a device id or anything else a device could be told apart by.

/** By the screen's shortest side in density-independent points, as Material's breakpoints do. */
public fun deviceClass(shortestSide: Double): String = if (shortestSide < TABLET_DP) "phone" else "tablet"

private const val TABLET_DP = 600.0

/** `android`, `ios`, or the desktop JVM's OS (`macos`, `windows`, `linux`). */
public expect fun osName(): String

/** The OS's version as the platform tells it ("17.4.1"), or null. */
internal expect fun osVersion(): String?

/** [osName] and the OS's major version when the platform tells us. */
public fun osNameAndMajor(): Pair<String, String?> = osName() to majorOf(runCatching { osVersion() }.getOrNull())

private val LEADING_NUMBER = Regex("^\\d{1,8}")

/** "15", "17.4.1" → "15", "17". Anything that doesn't start with a number isn't sent. */
public fun majorOf(version: String?): String? = LEADING_NUMBER.find(version?.trim().orEmpty())?.value

/** [s] cut to [n] characters; empty is null. */
public fun cut(
    s: String?,
    n: Int,
): String? = if (s.isNullOrEmpty()) null else s.take(n)
