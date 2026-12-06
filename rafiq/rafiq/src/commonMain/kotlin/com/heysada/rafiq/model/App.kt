package com.heysada.rafiq.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

/** A client's own choices for its assistant. Null: the app's. */
@Serializable
public data class ClientSettings(
    /** What a new chat's own words are in (`en`, `ar`). */
    val language: String? = null,
    @SerialName("assistant_name") val assistantName: String? = null,
    val instructions: String? = null,
)

/** One field of a settings change: left as it is, cleared back to the app's, or set. */
public sealed interface Change<out T> {
    public data object Keep : Change<Nothing>

    public data object Clear : Change<Nothing>

    public data class Set<T>(val value: T) : Change<T>
}

/** What to change in a client's settings: only what isn't [Change.Keep] is sent. */
public data class SettingsChange(
    val language: Change<String> = Change.Keep,
    val assistantName: Change<String> = Change.Keep,
    val instructions: Change<String> = Change.Keep,
)

/** The app the session is in, as the SDK draws it. */
@Serializable
public data class AppInfo(
    @SerialName("app_id") val appId: String,
    val name: String,
    /** The server's language hint; apps have no language of their own, so the SDK speaks the device's. */
    val locale: String = "en",
    @SerialName("end_tenant_id") val endTenantId: String,
    /** The viewer, in the host's own terms. */
    val subject: String,
    @SerialName("subject_name") val subjectName: String,
    val scopes: List<String>,
    val settings: ClientSettings,
) {
    public fun can(scope: String): Boolean = scope in scopes
}

/** The scopes the screens ask about. */
public object Scopes {
    public const val CHAT: String = "chat"
    public const val KNOWLEDGE_READ: String = "kb.read"
    public const val KNOWLEDGE_WRITE: String = "kb.write"
    public const val SETTINGS_WRITE: String = "settings.write"
}

/** Who the session is. */
@Serializable
public data class SessionInfo(
    @SerialName("org_id") val orgId: String,
    @SerialName("app_id") val appId: String,
    @SerialName("end_tenant_id") val endTenantId: String,
    @SerialName("external_ref") val externalRef: String,
    val subject: String,
    @SerialName("subject_name") val subjectName: String = "",
    val scopes: List<String>,
    @SerialName("expires_at") val expiresAt: String,
)

/** One thing the assistant should know for this client. */
@Serializable
public data class KnowledgeEntry(
    val id: String,
    val title: String,
    val facts: String,
    val enabled: Boolean,
    /** `sdk` (written here or from code) or `chat` (taught in a chat). */
    val source: String,
    @SerialName("updated_at") val updatedAt: String? = null,
)

/** One complete skill in the signed client's private layer. */
@Serializable
public data class Skill(
    val id: String,
    val revision: Int,
    val name: String,
    val content: String,
    @SerialName("trigger_words") val triggerWords: List<String> = emptyList(),
    val facts: String,
    @SerialName("apply_to") val applyTo: List<String> = listOf("text"),
    @SerialName("when") val activation: String = "always",
    val status: String = "active",
    val source: String,
)

/** The seven editable fields; provenance belongs to the authenticated server. */
@Serializable
public data class SkillInput(
    val name: String,
    val content: String,
    @SerialName("trigger_words") val triggerWords: List<String> = emptyList(),
    val facts: String,
    @SerialName("apply_to") val applyTo: List<String> = listOf("text"),
    @SerialName("when") val activation: String = "always",
    val status: String = "active",
)

/** One API call the SDK makes inside the host app. */
@Serializable
public data class ClientCallSpec(
    val name: String,
    val description: String,
    val method: String,
    @SerialName("url_template") val urlTemplate: String,
    @SerialName("input_schema") val inputSchema: JsonObject? = null,
    val show: List<String>? = null,
    val confirm: Boolean = false,
)

/** A tool the session's app and client can use. */
@Serializable
public data class ConnectionTool(
    @SerialName("connection_id") val connectionId: String,
    val connection: String,
    val kind: String,
    val name: String,
    val tool: String,
    val description: String,
    @SerialName("input_schema") val inputSchema: JsonObject,
    val confirm: Boolean,
    val call: ClientCallSpec? = null,
)
