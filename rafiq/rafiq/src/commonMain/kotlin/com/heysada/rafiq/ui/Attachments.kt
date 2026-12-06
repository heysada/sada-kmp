package com.heysada.rafiq.ui

/** A file the person chose to send. */
public class PickedFile(
    public val name: String,
    public val contentType: String,
    public val bytes: ByteArray,
    /** A voice note's length. */
    public val durationMillis: Long? = null,
)

/**
 * Lets the person choose a file to attach: the host's own picker (a photo picker, a document
 * picker, a recorder). Null: the composer has no attach button.
 */
public fun interface AttachmentPicker {
    public suspend fun pick(): PickedFile?
}
