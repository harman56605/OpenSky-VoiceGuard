package com.opensky.android.voice

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import com.opensky.android.debug.CrashLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlin.math.sqrt

data class RecordingResult(
    val pcm: ShortArray,
    val error: String? = null
)

class AudioRecorder {

    companion object {
        const val SAMPLE_RATE = 16000
    }

    @SuppressLint("MissingPermission")
    suspend fun recordUntilStopped(
        maxDurationMs: Long = 6000L,
        onAmplitude: (Float) -> Unit = {},
        shouldStop: () -> Boolean
    ): RecordingResult = withContext(Dispatchers.IO) {
        val minBuf = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        CrashLogger.log("AUDIO", "getMinBufferSize=$minBuf")
        if (minBuf <= 0) {
            val msg = "Microphone buffer unavailable (code $minBuf)."
            CrashLogger.log("AUDIO_ERR", msg)
            return@withContext RecordingResult(ShortArray(0), msg)
        }

        val bufSize = (minBuf * 2).coerceAtLeast(6400)
        val recorder = createRecorder(bufSize)
        if (recorder == null) {
            val msg = "Could not initialize microphone. Check if another app is using it."
            CrashLogger.log("AUDIO_ERR", msg)
            return@withContext RecordingResult(ShortArray(0), msg)
        }

        val chunks = ArrayList<ShortArray>()
        val buffer = ShortArray(1600)
        val startTime = System.currentTimeMillis()
        var lastEmit = 0L

        try {
            recorder.startRecording()
            CrashLogger.log("AUDIO", "Recording started")
            while (isActive && !shouldStop()) {
                if (System.currentTimeMillis() - startTime >= maxDurationMs) break
                val read = recorder.read(buffer, 0, buffer.size)
                if (read > 0) {
                    chunks.add(buffer.copyOf(read))
                    val now = System.currentTimeMillis()
                    if (now - lastEmit >= 80L) {
                        lastEmit = now
                        var sumSq = 0.0
                        for (i in 0 until read) {
                            val s = buffer[i].toDouble()
                            sumSq += s * s
                        }
                        val rms = sqrt(sumSq / read).toFloat() / 32768f
                        val level = (rms * 6f).coerceIn(0.08f, 1f)
                        // ALWAYS emit UI updates on Main thread to prevent Compose crashes!
                        withContext(Dispatchers.Main) {
                            onAmplitude(level)
                        }
                    }
                } else if (read < 0) {
                    CrashLogger.log("AUDIO_WARN", "AudioRecord.read returned $read")
                    break
                }
            }
        } catch (t: Throwable) {
            val msg = "Recording failed: ${t.javaClass.simpleName}: ${t.message}"
            CrashLogger.log("AUDIO_ERR", msg)
            return@withContext RecordingResult(ShortArray(0), msg)
        } finally {
            try {
                if (recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                    recorder.stop()
                }
            } catch (_: Throwable) {}
            try {
                recorder.release()
            } catch (_: Throwable) {}
            CrashLogger.log("AUDIO", "Recording stopped, chunks=${chunks.size}")
        }

        val total = chunks.sumOf { it.size }
        val result = ShortArray(total)
        var offset = 0
        for (c in chunks) {
            c.copyInto(result, offset)
            offset += c.size
        }
        RecordingResult(result, null)
    }

    @SuppressLint("MissingPermission")
    private fun createRecorder(bufSize: Int): AudioRecord? {
        val sources = listOf(
            "MIC" to MediaRecorder.AudioSource.MIC,
            "VOICE_RECOGNITION" to MediaRecorder.AudioSource.VOICE_RECOGNITION,
            "DEFAULT" to MediaRecorder.AudioSource.DEFAULT
        )
        for ((name, src) in sources) {
            try {
                val rec = AudioRecord(
                    src,
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufSize
                )
                if (rec.state == AudioRecord.STATE_INITIALIZED) {
                    CrashLogger.log("AUDIO", "Initialized with source=$name")
                    return rec
                }
                CrashLogger.log("AUDIO_WARN", "Source $name state=${rec.state}")
                rec.release()
            } catch (t: Throwable) {
                CrashLogger.log("AUDIO_WARN", "Source $name failed: ${t.javaClass.simpleName}: ${t.message}")
            }
        }
        return null
    }
}
