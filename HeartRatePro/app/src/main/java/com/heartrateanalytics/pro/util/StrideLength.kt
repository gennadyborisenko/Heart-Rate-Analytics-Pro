package com.heartrateanalytics.pro.util

import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Learns the user's step length from calibration runs — sessions on a measured loop where the
 * distance is known in advance (a 400 m stadium lap, a measured block). Step length is
 * `distance / steps`, and several runs let the app model how it changes with cadence instead of
 * trusting a height-based guess.
 *
 * Kept free of Android so the statistics can be unit-tested.
 */
object StrideLength {

    /** Plausible bounds for a human step; anything outside is a mis-tap or a broken count. */
    const val MIN_STEP_M = 0.35
    const val MAX_STEP_M = 2.5

    /** Minimum steps in a run before it teaches anything useful. */
    const val MIN_STEPS = 100

    /** Cadence spread needed before a cadence-dependent model makes sense. */
    private const val MIN_CADENCE_SPREAD = 12

    private const val MIN_SAMPLES_FOR_SLOPE = 3

    /** One calibration run. */
    data class Sample(
        val distanceMeters: Int,
        val steps: Int,
        val cadenceSpm: Int = 0
    ) {
        val stepLength: Double
            get() = if (steps > 0) distanceMeters.toDouble() / steps else 0.0
    }

    /**
     * @param stepLength weighted mean step length (metres per step)
     * @param spread standard deviation of the per-run step lengths, metres
     * @param usesCadence true when a slope was fitted and is trustworthy
     */
    data class Model(
        val samples: Int,
        val stepLength: Double,
        val spread: Double,
        val intercept: Double = stepLength,
        val slopePerSpm: Double = 0.0,
        val usesCadence: Boolean = false,
        val rSquared: Double = 0.0
    ) {
        fun stepLengthFor(cadenceSpm: Int): Double {
            if (!usesCadence || cadenceSpm <= 0) return stepLength
            return (intercept + slopePerSpm * cadenceSpm).coerceIn(MIN_STEP_M, MAX_STEP_M)
        }

        fun distanceMeters(steps: Int, cadenceSpm: Int = 0): Int {
            if (steps <= 0) return 0
            return (steps * stepLengthFor(cadenceSpm)).roundToInt()
        }

        /** Rough confidence flag for the UI: enough runs and a tight spread. */
        val isConfident: Boolean
            get() = samples >= 3 && spread <= 0.08
    }

    /** Drops runs that cannot be real: too few steps or an impossible step length. */
    fun usable(samples: List<Sample>): List<Sample> = samples.filter {
        it.steps >= MIN_STEPS && it.stepLength in MIN_STEP_M..MAX_STEP_M
    }

    fun model(samples: List<Sample>): Model? {
        val valid = usable(samples)
        if (valid.isEmpty()) return null

        // Distance-weighted mean: a long run carries more evidence than a short one.
        val totalSteps = valid.sumOf { it.steps }
        val totalDistance = valid.sumOf { it.distanceMeters }
        val mean = totalDistance.toDouble() / totalSteps

        val spread = if (valid.size < 2) {
            0.0
        } else {
            sqrt(valid.sumOf { (it.stepLength - mean) * (it.stepLength - mean) } / (valid.size - 1))
        }

        val cadences = valid.map { it.cadenceSpm }.filter { it > 0 }
        val spreadOk = cadences.size == valid.size &&
            (cadences.max() - cadences.min()) >= MIN_CADENCE_SPREAD

        if (valid.size < MIN_SAMPLES_FOR_SLOPE || !spreadOk) {
            return Model(valid.size, mean, spread)
        }

        val fit = linearFit(valid) ?: return Model(valid.size, mean, spread)
        // A slope must be physiologically sensible: longer steps at higher cadence, but not
        // absurdly so; otherwise the mean is the safer estimate.
        val slopeOk = fit.slope > 0.0 && fit.slope < 0.02 && fit.rSquared >= 0.3
        return if (slopeOk) {
            Model(
                samples = valid.size,
                stepLength = mean,
                spread = spread,
                intercept = fit.intercept,
                slopePerSpm = fit.slope,
                usesCadence = true,
                rSquared = fit.rSquared
            )
        } else {
            Model(valid.size, mean, spread)
        }
    }

    private data class Fit(val slope: Double, val intercept: Double, val rSquared: Double)

    private fun linearFit(samples: List<Sample>): Fit? {
        val xs = samples.map { it.cadenceSpm.toDouble() }
        val ys = samples.map { it.stepLength }
        val n = xs.size
        val meanX = xs.average()
        val meanY = ys.average()
        val sxx = xs.sumOf { (it - meanX) * (it - meanX) }
        if (sxx == 0.0) return null
        val sxy = xs.indices.sumOf { (xs[it] - meanX) * (ys[it] - meanY) }
        val slope = sxy / sxx
        val intercept = meanY - slope * meanX
        val ssTot = ys.sumOf { (it - meanY) * (it - meanY) }
        val ssRes = xs.indices.sumOf { i ->
            val predicted = intercept + slope * xs[i]
            (ys[i] - predicted) * (ys[i] - predicted)
        }
        val rSquared = if (ssTot == 0.0) 0.0 else 1.0 - ssRes / ssTot
        return Fit(slope, intercept, rSquared)
    }
}
