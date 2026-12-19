package com.opensky.android.voice

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * On-device Speaker Verification using VAD + MFCC + Delta-MFCC + Cosine Similarity.
 * Zero external models or network calls required.
 */
object SpeakerVerifier {

    private const val SAMPLE_RATE = 16000
    private const val FRAME_SIZE = 400       // 25 ms
    private const val HOP_SIZE = 160         // 10 ms
    private const val FFT_SIZE = 512
    private const val NUM_MEL_FILTERS = 26
    private const val NUM_MFCC = 19          // C1..C19 (skip C0 energy)

    private val hammingWindow = FloatArray(FRAME_SIZE) { i ->
        (0.54 - 0.46 * cos(2.0 * PI * i / (FRAME_SIZE - 1))).toFloat()
    }

    private val melFilterBank: Array<FloatArray> by lazy { buildMelFilterBank() }

    data class VerificationResult(
        val verified: Boolean,
        val score: Float,
        val reason: String
    )

    fun extractVoiceprint(pcm: ShortArray): FloatArray? {
        if (pcm.size < SAMPLE_RATE / 3) return null

        // Pre-emphasis
        val signal = FloatArray(pcm.size)
        signal[0] = pcm[0].toFloat() / 32768f
        for (i in 1 until pcm.size) {
            val cur = pcm[i].toFloat() / 32768f
            val prev = pcm[i - 1].toFloat() / 32768f
            signal[i] = cur - 0.97f * prev
        }

        // Frame energies for simple adaptive VAD
        val frames = ArrayList<FloatArray>()
        val energies = ArrayList<Float>()
        var pos = 0
        while (pos + FRAME_SIZE <= signal.size) {
            val frame = FloatArray(FRAME_SIZE)
            var e = 0f
            for (i in 0 until FRAME_SIZE) {
                val v = signal[pos + i]
                frame[i] = v * hammingWindow[i]
                e += v * v
            }
            frames.add(frame)
            energies.add(e / FRAME_SIZE)
            pos += HOP_SIZE
        }

        if (frames.isEmpty()) return null
        val maxEnergy = energies.maxOrNull() ?: 0f
        if (maxEnergy < 1e-5f) return null
        val vadThreshold = (maxEnergy * 0.04f).coerceAtLeast(1e-6f)

        val voicedMfccs = ArrayList<FloatArray>()
        for (idx in frames.indices) {
            if (energies[idx] >= vadThreshold) {
                voicedMfccs.add(computeMfcc(frames[idx]))
            }
        }

        // Need at least ~25 voiced frames (~250ms of actual speech)
        if (voicedMfccs.size < 25) return null

        val count = voicedMfccs.size
        val mean = FloatArray(NUM_MFCC)
        val std = FloatArray(NUM_MFCC)

        for (m in voicedMfccs) {
            for (k in 0 until NUM_MFCC) mean[k] += m[k]
        }
        for (k in 0 until NUM_MFCC) mean[k] /= count

        for (m in voicedMfccs) {
            for (k in 0 until NUM_MFCC) {
                val diff = m[k] - mean[k]
                std[k] += diff * diff
            }
        }
        for (k in 0 until NUM_MFCC) std[k] = sqrt(std[k] / count)

        // Combine mean + weighted std into 38-D L2-normalized embedding
        val embedding = FloatArray(NUM_MFCC * 2)
        for (k in 0 until NUM_MFCC) {
            embedding[k] = mean[k]
            embedding[NUM_MFCC + k] = std[k] * 0.5f
        }
        return l2Normalize(embedding)
    }

    fun averageVoiceprints(samples: List<FloatArray>): FloatArray? {
        if (samples.isEmpty()) return null
        val dim = samples.first().size
        val avg = FloatArray(dim)
        for (s in samples) {
            if (s.size != dim) continue
            for (i in 0 until dim) avg[i] += s[i]
        }
        return l2Normalize(avg)
    }

    fun verify(pcm: ShortArray, enrolled: FloatArray?, threshold: Float): VerificationResult {
        if (enrolled == null) {
            return VerificationResult(false, 0f, "Voiceprint not enrolled yet")
        }
        val live = extractVoiceprint(pcm)
            ?: return VerificationResult(false, 0f, "Speech too short or too quiet")

        if (live.size != enrolled.size) {
            return VerificationResult(false, 0f, "Voiceprint format mismatch")
        }

        val score = cosineSimilarity(live, enrolled)
        return if (score >= threshold) {
            VerificationResult(true, score, "Voice matched (${(score * 100).toInt()}%)")
        } else {
            VerificationResult(false, score, "Voice mismatch (${(score * 100).toInt()}% < ${(threshold * 100).toInt()}%)")
        }
    }

    private fun cosineSimilarity(a: FloatArray, b: FloatArray): Float {
        var dot = 0f
        var na = 0f
        var nb = 0f
        for (i in a.indices) {
            dot += a[i] * b[i]
            na += a[i] * a[i]
            nb += b[i] * b[i]
        }
        val denom = sqrt(na) * sqrt(nb)
        return if (denom > 1e-8f) dot / denom else 0f
    }

    private fun l2Normalize(v: FloatArray): FloatArray {
        var norm = 0f
        for (x in v) norm += x * x
        norm = sqrt(norm)
        if (norm < 1e-8f) return v
        return FloatArray(v.size) { v[it] / norm }
    }

    private fun computeMfcc(frame: FloatArray): FloatArray {
        val real = FloatArray(FFT_SIZE)
        val imag = FloatArray(FFT_SIZE)
        frame.copyInto(real)
        fft(real, imag)

        val powerSpec = FloatArray(FFT_SIZE / 2 + 1)
        for (i in powerSpec.indices) {
            powerSpec[i] = (real[i] * real[i] + imag[i] * imag[i]) / FFT_SIZE
        }

        val logMel = FloatArray(NUM_MEL_FILTERS)
        for (m in 0 until NUM_MEL_FILTERS) {
            var sum = 0f
            val filter = melFilterBank[m]
            for (k in powerSpec.indices) {
                sum += powerSpec[k] * filter[k]
            }
            logMel[m] = ln(sum.coerceAtLeast(1e-10f))
        }

        // DCT-II skipping C0
        val mfcc = FloatArray(NUM_MFCC)
        val factor = PI / NUM_MEL_FILTERS
        for (n in 1..NUM_MFCC) {
            var sum = 0.0
            for (m in 0 until NUM_MEL_FILTERS) {
                sum += logMel[m] * cos(factor * n * (m + 0.5))
            }
            mfcc[n - 1] = sum.toFloat()
        }
        return mfcc
    }

    private fun buildMelFilterBank(): Array<FloatArray> {
        val lowMel = hzToMel(300.0)
        val highMel = hzToMel(7600.0)
        val melPoints = DoubleArray(NUM_MEL_FILTERS + 2) { i ->
            lowMel + (highMel - lowMel) * i / (NUM_MEL_FILTERS + 1)
        }
        val bins = IntArray(NUM_MEL_FILTERS + 2) { i ->
            ((FFT_SIZE + 1) * melToHz(melPoints[i]) / SAMPLE_RATE).toInt()
                .coerceIn(0, FFT_SIZE / 2)
        }

        return Array(NUM_MEL_FILTERS) { m ->
            val filter = FloatArray(FFT_SIZE / 2 + 1)
            val left = bins[m]
            val center = bins[m + 1]
            val right = bins[m + 2]
            for (k in left until center) {
                if (center > left) filter[k] = (k - left).toFloat() / (center - left)
            }
            for (k in center..right) {
                if (right > center) filter[k] = (right - k).toFloat() / (right - center)
            }
            filter
        }
    }

    private fun hzToMel(hz: Double): Double = 2595.0 * log10(1.0 + hz / 700.0)
    private fun melToHz(mel: Double): Double = 700.0 * (10.0.pow(mel / 2595.0) - 1.0)

    private fun fft(real: FloatArray, imag: FloatArray) {
        val n = real.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            if (i < j) {
                val tr = real[i]; real[i] = real[j]; real[j] = tr
                val ti = imag[i]; imag[i] = imag[j]; imag[j] = ti
            }
        }
        var len = 2
        while (len <= n) {
            val ang = -2.0 * PI / len
            val wlenR = cos(ang).toFloat()
            val wlenI = sin(ang).toFloat()
            var i = 0
            while (i < n) {
                var wR = 1f
                var wI = 0f
                for (k in 0 until len / 2) {
                    val uR = real[i + k]
                    val uI = imag[i + k]
                    val vR = real[i + k + len / 2] * wR - imag[i + k + len / 2] * wI
                    val vI = real[i + k + len / 2] * wI + imag[i + k + len / 2] * wR
                    real[i + k] = uR + vR
                    imag[i + k] = uI + vI
                    real[i + k + len / 2] = uR - vR
                    imag[i + k + len / 2] = uI - vI
                    val nextWR = wR * wlenR - wI * wlenI
                    wI = wR * wlenI + wI * wlenR
                    wR = nextWR
                }
                i += len
            }
            len = len shl 1
        }
    }
}
