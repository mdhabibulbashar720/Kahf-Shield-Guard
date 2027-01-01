package com.example.ai

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.sqrt

data class VoiceAnalysisResult(
    val isVoiceActive: Boolean,
    val isFemaleVoice: Boolean,
    val isMaleVoice: Boolean,
    val pitchHz: Int,
    val confidence: Float,
    val rmsDb: Float,
    val peakAmplitude: Int
)

/**
 * 100% offline DSP-based female-only voice detector.
 * Designed strictly so ONLY female speech triggers silence:
 *  - RMS Energy Voice Activity Detection (VAD) + Peak amplitude tracking
 *  - Zero-Crossing Rate (ZCR) noise/hiss gate
 *  - Normalized Autocorrelation Pitch (F0) with 2x & 3x sub-harmonic octave guards
 *    (Male typical F0: 80–158 Hz, Female typical F0: 170–310 Hz)
 *  - Goertzel spectral band energy ratios (male F0 vs female F0 vs speech formants vs bass/hiss)
 *  - Immediate male-voice rejection so male speech & non-female audio stay unmuted
 */
class FemaleVoiceDetector(
    private val sampleRate: Int = 16000
) {
    private val minLag = (sampleRate / MAX_PITCH_HZ).coerceAtLeast(2)
    private val maxLag = (sampleRate / MIN_PITCH_HZ).coerceAtLeast(minLag + 1)

    private var smoothedConfidence = 0f

    private var scratchNormalized = FloatArray(0)
    private var scratchWindowed = FloatArray(0)
    private var hannWindow = FloatArray(0)

    fun reset() {
        smoothedConfidence = 0f
    }

    fun analyze(
        pcm: ShortArray,
        length: Int,
        sensitivityThreshold: Float
    ): VoiceAnalysisResult {
        if (length < maxLag + 64) {
            smoothedConfidence *= 0.6f
            return VoiceAnalysisResult(false, false, false, 0, smoothedConfidence, -90f, 0)
        }

        ensureScratchBuffers(length)

        // 1. Convert PCM 16-bit to float [-1, 1], track peak amplitude, compute DC mean
        var sum = 0.0
        var peak = 0
        for (i in 0 until length) {
            val raw = pcm[i]
            val absRaw = abs(raw.toInt())
            if (absRaw > peak) peak = absRaw
            val s = raw / 32768f
            scratchNormalized[i] = s
            sum += s
        }
        val mean = (sum / length).toFloat()

        // 2. Remove DC offset, apply Hann window, compute RMS & Zero-Crossing Rate
        var energySum = 0.0
        var zeroCrossings = 0
        var prev = 0f
        for (i in 0 until length) {
            val centered = scratchNormalized[i] - mean
            scratchNormalized[i] = centered
            scratchWindowed[i] = centered * hannWindow[i]
            energySum += (centered * centered)
            if (i > 0 && ((centered >= 0f && prev < 0f) || (centered < 0f && prev >= 0f))) {
                zeroCrossings++
            }
            prev = centered
        }

        val rms = sqrt(energySum / length).toFloat()
        val rmsDb = if (rms > 1e-6f) (20.0 * log10(rms.toDouble())).toFloat() else -90f
        val zcr = zeroCrossings.toFloat() / length.toFloat()

        // Silence / very quiet background gate — never silence non-female silence
        if (rms < MIN_RMS_THRESHOLD) {
            smoothedConfidence *= 0.55f
            return VoiceAnalysisResult(
                isVoiceActive = false,
                isFemaleVoice = false,
                isMaleVoice = false,
                pitchHz = 0,
                confidence = smoothedConfidence,
                rmsDb = rmsDb,
                peakAmplitude = peak
            )
        }

        // 3. Normalized Autocorrelation for pitch (F0)
        val windowLen = length - maxLag
        var bestLag = -1
        var bestCorr = 0f
        val corrCurve = FloatArray(maxLag - minLag + 1)

        var baseEnergy = 0.0
        for (i in 0 until windowLen) {
            val v = scratchNormalized[i]
            baseEnergy += v * v
        }

        if (baseEnergy < 1e-7) {
            smoothedConfidence *= 0.55f
            return VoiceAnalysisResult(false, false, false, 0, smoothedConfidence, rmsDb, peak)
        }

        for (lag in minLag..maxLag) {
            var cross = 0.0
            var shiftedEnergy = 0.0
            for (i in 0 until windowLen) {
                val a = scratchNormalized[i]
                val b = scratchNormalized[i + lag]
                cross += a * b
                shiftedEnergy += b * b
            }
            val denom = sqrt(baseEnergy * shiftedEnergy)
            val normCorr = if (denom > 1e-7) (cross / denom).toFloat() else 0f
            corrCurve[lag - minLag] = normCorr
            if (normCorr > bestCorr) {
                bestCorr = normCorr
                bestLag = lag
            }
        }

        // Sub-harmonic (octave-halving & triple-lag) safeguards:
        // Prevents a strong 2nd or 3rd harmonic of a male voice from ever triggering female silence.
        if (bestLag > 0) {
            val tripleLag = bestLag * 3
            if (tripleLag in minLag..maxLag) {
                val sub3Corr = corrCurve[tripleLag - minLag]
                if (sub3Corr >= bestCorr * 0.80f && sub3Corr >= MIN_VOICING_CORR) {
                    bestLag = tripleLag
                    bestCorr = sub3Corr
                }
            }
            val doubleLag = bestLag * 2
            if (doubleLag in minLag..maxLag) {
                val sub2Corr = corrCurve[doubleLag - minLag]
                if (sub2Corr >= bestCorr * 0.80f && sub2Corr >= MIN_VOICING_CORR) {
                    bestLag = doubleLag
                    bestCorr = sub2Corr
                }
            }
        }

        // Parabolic interpolation around bestLag for smooth pitch accuracy
        val refinedLag = if (bestLag > minLag && bestLag < maxLag) {
            val left = corrCurve[bestLag - minLag - 1]
            val mid = corrCurve[bestLag - minLag]
            val right = corrCurve[bestLag - minLag + 1]
            val denom = (left - 2f * mid + right)
            if (abs(denom) > 1e-5f) {
                val shift = 0.5f * (left - right) / denom
                bestLag + shift.coerceIn(-0.5f, 0.5f)
            } else {
                bestLag.toFloat()
            }
        } else {
            bestLag.toFloat()
        }

        val pitchHz = if (refinedLag > 0f && bestCorr >= MIN_VOICING_CORR) {
            (sampleRate / refinedLag).toInt()
        } else {
            0
        }

        // 4. Goertzel band energies for strict female speech vs male/music/noise separation
        val maleF0Energy = averageBandEnergy(scratchWindowed, length, MALE_F0_FREQS)
        val femaleF0Energy = averageBandEnergy(scratchWindowed, length, FEMALE_F0_FREQS)
        val formantEnergy = averageBandEnergy(scratchWindowed, length, VOCAL_FORMANT_FREQS)
        val hissEnergy = averageBandEnergy(scratchWindowed, length, HIGH_HISS_FREQS)

        val vocalPresence = maleF0Energy + femaleF0Energy + formantEnergy
        val vocalToHissRatio = vocalPresence / (hissEnergy + 1e-7f)
        val femaleSpectralRatio = femaleF0Energy / (maleF0Energy + femaleF0Energy + 1e-7f)
        val formantRatio = formantEnergy / (vocalPresence + 1e-7f)

        // Human speech has periodic voicing, moderate ZCR, and audible mid-formants (rejects pure bass/beeps/hiss)
        val isVoicedSpeech = bestCorr >= MIN_VOICING_CORR &&
            zcr in 0.015f..0.33f &&
            pitchHz in MIN_PITCH_HZ..MAX_PITCH_HZ &&
            vocalToHissRatio > 0.42f &&
            formantRatio > 0.04f

        val isStrongMale = isVoicedSpeech && (
            pitchHz in MIN_PITCH_HZ..158 ||
                (pitchHz < 182 && maleF0Energy > femaleF0Energy * 1.18f)
            )

        val rawConfidence = when {
            !isVoicedSpeech || isStrongMale -> 0f
            pitchHz < 168 -> ((pitchHz - 158) / 10f).coerceIn(0f, 1f) * 0.30f
            pitchHz <= 305 -> {
                val base = 0.56f + ((bestCorr - MIN_VOICING_CORR) / (1f - MIN_VOICING_CORR)).coerceIn(0f, 1f) * 0.34f
                val spectralAdj = (femaleSpectralRatio - 0.40f).coerceIn(-0.26f, 0.22f)
                val voicingWeight = ((bestCorr - MIN_VOICING_CORR) / 0.42f).coerceIn(0.35f, 1f)
                ((base + spectralAdj) * (0.68f + 0.32f * voicingWeight)).coerceIn(0f, 1f)
            }
            pitchHz <= 345 -> {
                val base = 0.62f - ((pitchHz - 305) / 40f) * 0.30f
                val spectralAdj = (femaleSpectralRatio - 0.45f).coerceIn(-0.22f, 0.16f)
                (base + spectralAdj).coerceIn(0f, 1f)
            }
            else -> 0f
        }

        // Fast attack for female voice (silence immediately), fast drop for male/non-female (restore immediately)
        smoothedConfidence = when {
            isStrongMale -> smoothedConfidence * 0.25f
            rawConfidence > smoothedConfidence -> smoothedConfidence * 0.22f + rawConfidence * 0.78f
            else -> smoothedConfidence * 0.50f + rawConfidence * 0.50f
        }

        val threshold = sensitivityThreshold.coerceIn(0.35f, 0.90f)
        val isFemale = isVoicedSpeech && !isStrongMale && smoothedConfidence >= threshold

        return VoiceAnalysisResult(
            isVoiceActive = isVoicedSpeech,
            isFemaleVoice = isFemale,
            isMaleVoice = isStrongMale,
            pitchHz = pitchHz,
            confidence = smoothedConfidence,
            rmsDb = rmsDb,
            peakAmplitude = peak
        )
    }

    private fun ensureScratchBuffers(length: Int) {
        if (scratchNormalized.size != length) {
            scratchNormalized = FloatArray(length)
            scratchWindowed = FloatArray(length)
            hannWindow = FloatArray(length) { i ->
                (0.5 * (1.0 - cos(2.0 * PI * i / (length - 1).coerceAtLeast(1)))).toFloat()
            }
        }
    }

    private fun averageBandEnergy(samples: FloatArray, length: Int, freqsHz: FloatArray): Float {
        var total = 0f
        for (freq in freqsHz) {
            total += goertzelPower(samples, length, freq)
        }
        return total / freqsHz.size
    }

    private fun goertzelPower(samples: FloatArray, length: Int, targetFreqHz: Float): Float {
        val omega = (2.0 * PI * targetFreqHz / sampleRate)
        val coeff = (2.0 * cos(omega)).toFloat()
        var sPrev = 0f
        var sPrev2 = 0f
        for (i in 0 until length) {
            val s = samples[i] + coeff * sPrev - sPrev2
            sPrev2 = sPrev
            sPrev = s
        }
        val power = sPrev2 * sPrev2 + sPrev * sPrev - coeff * sPrev * sPrev2
        return (power / (length * length).coerceAtLeast(1)).coerceAtLeast(0f)
    }

    companion object {
        private const val MIN_PITCH_HZ = 80
        private const val MAX_PITCH_HZ = 350
        private const val MIN_RMS_THRESHOLD = 0.014f
        private const val MIN_VOICING_CORR = 0.44f

        private val MALE_F0_FREQS = floatArrayOf(92f, 112f, 132f, 152f)
        private val FEMALE_F0_FREQS = floatArrayOf(180f, 210f, 240f, 275f, 305f)
        private val VOCAL_FORMANT_FREQS = floatArrayOf(950f, 1400f, 1950f, 2550f)
        private val HIGH_HISS_FREQS = floatArrayOf(3800f, 4600f, 5400f)
    }
}
