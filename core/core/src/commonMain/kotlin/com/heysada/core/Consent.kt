package com.heysada.core

// Whether the SDK may collect at all (error-telemetry.md §5, §7), and who the user is (ADR 013).
// Both survive a relaunch: an opt-out stays out, and a crash reported on the next launch still
// names the user the host identified.

public class Consent(
    public val store: KeyValueStore,
    /** The store keys' prefix, one per SDK: `errors` → `errors.enabled`, `errors.consent`. */
    public val prefix: String,
    /** Strict mode: nothing is collected until the host calls [grant]. */
    public val requireConsent: Boolean = false,
) {
    private var on = true
    private var granted = false

    /** Collect now? Read after [load]; before it, the strict answer. */
    public val allowed: Boolean get() = on && (!requireConsent || granted)
    public val enabled: Boolean get() = on

    public suspend fun load() {
        guarded {
            on = store.get("$prefix.enabled") != "false"
            granted = store.get("$prefix.consent") == "granted"
        } // no storage: the defaults stand for this session
    }

    public suspend fun setEnabled(enabled: Boolean) {
        on = enabled
        save("$prefix.enabled", if (enabled) null else "false")
    }

    public suspend fun grant() {
        granted = true
        save("$prefix.consent", "granted")
    }

    public suspend fun revoke() {
        granted = false
        save("$prefix.consent", null)
    }

    private suspend fun save(
        key: String,
        value: String?,
    ) {
        guarded { if (value == null) store.remove(key) else store.set(key, value) } // it holds for this session
    }
}

/**
 * The host's own opaque id for its user (ADR 013): never an email, a name or a device id. With
 * identity verification (ADR 034 §6) the host's server also hands the app the user's hash,
 * `hex(HMAC-SHA256(identity secret, user id))`, which proves the id is the host's own: the SDK
 * keeps it with the id and sends it as `X-User-Hash`. It is no secret (it names one user only), so
 * it is kept across launches like the id.
 */
public class Identity(
    public val store: KeyValueStore,
    public val prefix: String,
) {
    public var userId: String? = null
        private set

    /** The hash the host gave with [userId], or null (verification off, or no user). */
    public var userHash: String? = null
        private set

    public suspend fun load() {
        guarded {
            userId = store.get("$prefix.user")
            userHash = if (userId == null) null else store.get("$prefix.user_hash")
        }
    }

    /**
     * Set (or, with null, forget) the user, and the [userHash] that vouches for them. Longer than
     * 128 characters is cut, as the wire allows. A user without a hash keeps none: a hash is only
     * ever the one given with its id.
     */
    public suspend fun identify(
        userId: String?,
        userHash: String? = null,
    ) {
        val id = userId?.trim()
        this.userId = if (id.isNullOrEmpty()) null else id.take(MAX_USER_ID)
        val hash = userHash?.trim()?.lowercase()
        this.userHash = if (this.userId == null || hash.isNullOrEmpty()) null else hash
        guarded {
            this.userId?.let { store.set("$prefix.user", it) } ?: store.remove("$prefix.user")
            this.userHash?.let { store.set("$prefix.user_hash", it) } ?: store.remove("$prefix.user_hash")
        }
    }

    private companion object {
        const val MAX_USER_ID = 128
    }
}

/** Runs [body]; a storage failure leaves the value held for this session only. */
internal inline fun guarded(body: () -> Unit) {
    orNull(body)
}
