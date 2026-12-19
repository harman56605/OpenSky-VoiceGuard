package com.opensky.android.voice

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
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
        if (minBuf <= 0) {
            return@withContext RecordingResult(
                ShortArray(0),
                "Microphone buffer unavailable on this device."
            )
        }

        val bufSize = (minBuf * 2).coerceAtLeast(6400)
        val recorder = createRecorder(bufSize)
            ?: return@withContext RecordingResult(
                ShortArray(0),
                "Could not initialize microphone. Check if another app is using it."
            )

        val chunks = ArrayList<ShortArray>()
        val buffer = ShortArray(1600)
        val startTime = System.currentTimeMillis()

        try {
            recorder.startRecording()
            while (isActive && !shouldStop()) {
                if (System.currentTimeMillis() - startTime >= maxDurationMs) break
                val read = recorder.read(buffer, 0, buffer.size)
                if (read > 0) {
                    chunks.add(buffer.copyOf(read))
                    var sumSq = 0.0
                    for (i in 0 until read) {
                        val s = buffer[i].toDouble()
                        sumSq += s * s
                    }
                    val rms = sqrt(sumSq / read).toFloat() / 32768f
                    onAmplitude((rms * 6f).coerceIn(0f, 1f))
                } else if (read < 0) {
                    break
                }
            }
        } catch (t: Throwable) {
            return@withContext RecordingResult(
                ShortArray(0),
                "Recording failed: ${t.message ?: "Unknown error"}"
            )
        } finally {
            try {
                if (recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                    recorder.stop()
                }
            } catch (_: Throwable) {}
            try {
                recorder.release()
            } catch (_: Throwable) {}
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
            MediaRecorder.AudioSource.MIC,
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            MediaRecorder.AudioSource.DEFAULT
        )
        for (src in sources) {
            try {
                val rec = AudioRecord(
                    src,
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufSize
                )
                if (rec.state == AudioRecord.STATE_INITIALIZED) {
                    return rec
                }
                rec.release()
            } catch (_: Throwable) {
                // Try next audio source
            }
        }
        return null
    }
}
