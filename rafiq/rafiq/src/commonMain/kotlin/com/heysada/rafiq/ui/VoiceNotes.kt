package com.heysada.rafiq.ui

import androidx.compose.runtime.Composable

/** The server's limit on a voice note. */
internal const val MAX_VOICE_SECONDS: Int = 300
private const val SECONDS_A_MINUTE = 60

/**
 * The device's microphone, recording one voice note at a time. The composer drives it: the SDK owns
 * recording, so every host gets the same voice notes, and a host only declares the permission
 * (`RECORD_AUDIO` on Android, `NSMicrophoneUsageDescription` on iOS).
 */
public interface VoiceRecorder {
    /** Asks for the microphone if it must. False: it was refused or can't be used. */
    public suspend fun start(): Boolean

    /** The finished recording, or null when there is nothing to send. */
    public suspend fun stop(): PickedFile?

    /** Stops and throws the recording away. */
    public fun cancel()
}

/** The platform's recorder; null where there is no microphone, and the composer has no mic button. */
@Composable
public expect fun rememberVoiceRecorder(): VoiceRecorder?

/** `0:07`, in digits that read the same in both directions. */
internal fun clock(seconds: Int): String = "${seconds / SECONDS_A_MINUTE}:${(seconds % SECONDS_A_MINUTE).toString().padStart(2, '0')}"
