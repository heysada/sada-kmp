package com.heysada.rafiq

import com.heysada.rafiq.model.Audience
import com.heysada.rafiq.model.Author
import com.heysada.rafiq.model.AuthorType
import com.heysada.rafiq.model.Message
import com.heysada.rafiq.model.MessageEnvelope
import com.heysada.rafiq.model.Part
import com.heysada.rafiq.model.Run
import com.heysada.rafiq.model.RunStatus
import com.heysada.rafiq.model.TextPart
import com.heysada.rafiq.model.Waiting

internal const val CHAT = "6fa459ea-ee8a-3ca4-894e-db77e160355e"
internal const val ME = "u-1"

internal fun envelope(
    id: String,
    seq: Long,
    version: Long = 1,
    text: String = "hello $id",
    author: AuthorType = AuthorType.Assistant,
    authorId: String? = null,
    parts: List<Part> = listOf(TextPart("t", text)),
    superseded: Boolean = false,
    runId: String? = null,
) = MessageEnvelope(
    seq = seq,
    version = version,
    runId = runId,
    superseded = superseded,
    message = Message(id, CHAT, Author(author, authorId), Audience.Ai, emptyList(), parts, createdAt = "2026-10-12T09:30:00Z"),
)

internal fun run(id: String = "r1", status: RunStatus = RunStatus.Running, startedBy: String = ME, waiting: Waiting? = null) =
    Run(id = id, status = status, startedBy = startedBy, waiting = waiting, createdAt = "2026-10-12T09:30:00Z")
