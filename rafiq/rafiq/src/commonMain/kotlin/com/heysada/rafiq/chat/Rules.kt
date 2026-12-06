package com.heysada.rafiq.chat

import com.heysada.rafiq.model.AuthorType
import com.heysada.rafiq.model.MessageEnvelope
import com.heysada.rafiq.model.Part
import com.heysada.rafiq.model.PreviewAction
import com.heysada.rafiq.model.PreviewPart
import com.heysada.rafiq.model.Run
import com.heysada.rafiq.model.RunStatus
import com.heysada.rafiq.model.WaitingOn

/**
 * Whether the viewer may answer [part] now: the run waits on exactly this part of this message,
 * and the viewer is the person it acts for; or the part is a view whose buttons still answer
 * ([actionable], the message's) and no run of the viewer's waits on something else first.
 * Everyone else in the chat sees the part without its controls.
 */
public fun canAnswer(run: Run?, messageId: String, part: Part, viewer: String?, actionable: List<String> = emptyList()): Boolean {
    if (viewer == null) return false
    val mine = run?.status == RunStatus.Waiting && run.startedBy == viewer
    val waitsHere = run?.waiting?.let { it.messageId == messageId && it.partId == part.id } == true
    return if (mine) waitsHere else part.id in actionable
}

/**
 * The buttons a preview shows: the ones it offers, and only while the run waits for a confirm on
 * this very part and the viewer started the run. Otherwise none: a preview that was answered, or
 * someone else's, is only read.
 */
public fun previewActions(run: Run?, messageId: String, part: PreviewPart, viewer: String?): List<PreviewAction> =
    if (run?.waiting?.on == WaitingOn.Confirm && canAnswer(run, messageId, part, viewer)) part.actions else emptyList()

/** The viewer's own message, which they may edit. */
public fun canEdit(envelope: MessageEnvelope, viewer: String?): Boolean =
    !envelope.superseded && envelope.message.author.type == AuthorType.Human && viewer != null && envelope.message.author.id == viewer

/** The latest answer of the AI, once no run is working: the one that can be asked for again. */
public fun canRegenerate(envelope: MessageEnvelope, messages: List<MessageEnvelope>, run: Run?): Boolean {
    if (run?.status?.active == true) return false
    val latest = messages.lastOrNull { !it.superseded && it.message.author.type == AuthorType.Assistant }
    return latest != null && latest.message.id == envelope.message.id
}
