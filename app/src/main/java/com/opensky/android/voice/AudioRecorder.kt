package com.opensky.android.voice

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlin.math.sqrt

class AudioRecorder {

    companion object {
        const val SAMPLE_RATE = 16000
    }

    @SuppressLint("MissingPermission")
    suspend fun recordUntilStopped(
        maxDurationMs: Long = 8000L,
        onAmplitude: (Float) -> Unit = {},
        shouldStop: () -> Boolean
    ): ShortArray = withContext(Dispatchers.IO) {
        val minBuf = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(3200)

        val recorder = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            minBuf * 2
        )

        val chunks = ArrayList<ShortArray>()
        val buffer = ShortArray(1600) // 100ms chunks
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
                }
            }
        } finally {
            try {
                recorder.stop()
            } catch (_: Exception) {}
            recorder.release()
        }

        val total = chunks.sumOf { it.size }
        val result = ShortArray(total)
        var offset = 0
        for (c in chunks) {
            c.copyInto(result, offset)
            offset += c.size
        }
        result
    }
}
