package com.heartrateanalytics.pro.util

import kotlin.math.roundToInt

/** Cadence maths kept free of Android so it can be unit-tested. */
object Cadence {

    /**
     * Steps per minute for a segment.
     *
     * @param steps steps counted inside the segment
     * @param durationMs segment duration; zero or negative returns 0
     */
    fun spm(steps: Int, durationMs: Long): Int {
        if (durationMs <= 0L || steps <= 0) return 0
        return (steps * 60_000.0 / durationMs).roundToInt()
    }

    /** Steps per minute over a whole session, rounded the same way. */
    fun average(totalSteps: Int, totalDurationMs: Long): Int = spm(totalSteps, totalDurationMs)
}
