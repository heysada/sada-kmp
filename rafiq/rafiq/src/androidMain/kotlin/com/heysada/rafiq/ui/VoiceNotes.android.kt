package com.heysada.rafiq.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaRecorder
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.time.TimeSource

private const val SAMPLE_RATE = 16_000
private const val BIT_RATE = 32_000

@Composable
public actual fun rememberVoiceRecorder(): VoiceRecorder? {
    val context = LocalContext.current.applicationContext
    val recorder = remember { AndroidVoiceRecorder(context) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        recorder.answered(it)
    }
    recorder.ask = { launcher.launch(Manifest.permission.RECORD_AUDIO) }
    DisposableEffect(Unit) { onDispose { recorder.cancel() } }
    return recorder
}

private class AndroidVoiceRecorder(private val context: Context) : VoiceRecorder {
    var ask: () -> Unit = {}
    private var answer: CompletableDeferred<Boolean>? = null
    private var recorder: MediaRecorder? = null
    private var file: File? = null
    private var started: TimeSource.Monotonic.ValueTimeMark? = null

    fun answered(granted: Boolean) {
        answer?.complete(granted)
    }

    private suspend fun allowed(): Boolean {
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) return true
        val waiting = CompletableDeferred<Boolean>().also { answer = it }
        ask()
        return waiting.await()
    }

    override suspend fun start(): Boolean {
        if (!allowed()) return false
        val out = File.createTempFile("voice-note", ".m4a", context.cacheDir)
        val made = MediaRecorder(context)
        return runCatching {
            made.setAudioSource(MediaRecorder.AudioSource.VOICE_RECOGNITION)
            made.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            made.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            made.setAudioChannels(1)
            made.setAudioSamplingRate(SAMPLE_RATE)
            made.setAudioEncodingBitRate(BIT_RATE)
            made.setOutputFile(out)
            made.prepare()
            made.start()
            recorder = made
            file = out
            started = TimeSource.Monotonic.markNow()
        }.onFailure {
            made.release()
            out.delete()
        }.isSuccess
    }

    override suspend fun stop(): PickedFile? {
        val made = recorder ?: return null
        val out = file ?: return null
        val length = started?.elapsedNow()?.inWholeMilliseconds
        recorder = null
        file = null
        // A recording stopped at once has no audio, and stop() says so by throwing.
        val finished = runCatching { made.stop() }.isSuccess
        made.release()
        val bytes = if (finished) withContext(Dispatchers.IO) { out.readBytes() } else null
        out.delete()
        return bytes?.let { PickedFile("voice-note.m4a", "audio/mp4", it, length) }
    }

    override fun cancel() {
        val made = recorder ?: return
        recorder = null
        runCatching { made.stop() }
        made.release()
        file?.delete()
        file = null
    }
}
