package com.heysada.rafiq.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.suspendCancellableCoroutine
import platform.AVFAudio.AVAudioRecorder
import platform.AVFAudio.AVAudioSession
import platform.AVFAudio.AVAudioSessionCategoryPlayAndRecord
import platform.AVFAudio.AVEncoderBitRateKey
import platform.AVFAudio.AVFormatIDKey
import platform.AVFAudio.AVNumberOfChannelsKey
import platform.AVFAudio.AVSampleRateKey
import platform.AVFAudio.setActive
import platform.CoreAudioTypes.kAudioFormatMPEG4AAC
import platform.Foundation.NSData
import platform.Foundation.NSFileManager
import platform.Foundation.NSNumber
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSURL
import platform.Foundation.NSUUID
import platform.Foundation.dataWithContentsOfURL
import platform.posix.memcpy
import kotlin.coroutines.resume
import kotlin.time.TimeSource

@Composable
public actual fun rememberVoiceRecorder(): VoiceRecorder? {
    val recorder = remember { IosVoiceRecorder() }
    DisposableEffect(Unit) { onDispose { recorder.cancel() } }
    return recorder
}

@OptIn(ExperimentalForeignApi::class)
private class IosVoiceRecorder : VoiceRecorder {
    private var recorder: AVAudioRecorder? = null
    private var file: NSURL? = null
    private var started: TimeSource.Monotonic.ValueTimeMark? = null

    private suspend fun allowed(): Boolean = suspendCancellableCoroutine { waiting ->
        AVAudioSession.sharedInstance().requestRecordPermission { waiting.resume(it) }
    }

    override suspend fun start(): Boolean {
        if (!allowed()) return false
        val session = AVAudioSession.sharedInstance()
        if (!session.setCategory(AVAudioSessionCategoryPlayAndRecord, error = null)) return false
        if (!session.setActive(true, error = null)) return false
        val out = NSURL.fileURLWithPath(NSTemporaryDirectory() + NSUUID().UUIDString + ".m4a")
        val settings = mapOf<Any?, Any?>(
            AVFormatIDKey to NSNumber(unsignedInt = kAudioFormatMPEG4AAC),
            AVSampleRateKey to NSNumber(double = 16_000.0),
            AVNumberOfChannelsKey to NSNumber(int = 1),
            AVEncoderBitRateKey to NSNumber(int = 32_000),
        )
        val made = AVAudioRecorder(uRL = out, settings = settings, error = null)
        if (!made.record()) return false
        recorder = made
        file = out
        started = TimeSource.Monotonic.markNow()
        return true
    }

    override suspend fun stop(): PickedFile? {
        val made = recorder ?: return null
        val out = file ?: return null
        val length = started?.elapsedNow()?.inWholeMilliseconds
        recorder = null
        file = null
        made.stop()
        val bytes = NSData.dataWithContentsOfURL(out)?.toBytes()
        NSFileManager.defaultManager.removeItemAtURL(out, error = null)
        return bytes?.takeIf { it.isNotEmpty() }?.let { PickedFile("voice-note.m4a", "audio/mp4", it, length) }
    }

    override fun cancel() {
        val made = recorder ?: return
        recorder = null
        made.stop()
        made.deleteRecording()
        file = null
    }

    private fun NSData.toBytes(): ByteArray {
        val size = length.toInt()
        val out = ByteArray(size)
        if (size > 0) out.usePinned { memcpy(it.addressOf(0), this.bytes, length) }
        return out
    }
}
