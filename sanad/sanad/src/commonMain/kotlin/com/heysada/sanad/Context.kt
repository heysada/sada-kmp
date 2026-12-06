package com.heysada.sanad

import com.heysada.core.cut

// The allowlisted context: only these fields, and the form lists them for the user.

private const val VERSION_CHARS = 32
private const val OS_CHARS = 16
private const val OS_VERSION_CHARS = 8

public fun buildContext(
    language: SupportLanguage,
    os: String,
    osVersion: String?,
    deviceClass: String,
    appVersion: String?,
    build: String?,
): DeviceContext =
    DeviceContext(
        appVersion = cut(appVersion, VERSION_CHARS),
        build = cut(build, VERSION_CHARS),
        os = cut(os, OS_CHARS),
        osVersion = cut(osVersion, OS_VERSION_CHARS),
        deviceClass = deviceClass,
        language = language.code,
    )

/** "Sent with your message: app version 4.2 · android 15 · phone · English", in the user's language. */
public fun describe(
    context: DeviceContext,
    t: Strings,
    language: SupportLanguage,
): String {
    fun latin(s: String) = if (language == SupportLanguage.Ar) isolate(s) else s
    val items =
        buildList {
            context.appVersion?.let { add(fill(t.appVersion, "v" to latin(it))) }
            context.build?.let { add(latin(it)) }
            context.os?.let { add(latin(listOfNotNull(it, context.osVersion).joinToString(" "))) }
            context.deviceClass?.let { add(t.deviceClass(it)) }
            add(t.languageName)
        }
    return fill(t.sentWith, "items" to items.joinToString(" · "))
}
