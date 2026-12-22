package com.heartrateanalytics.pro.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PulseZoneCalculatorTest {

    // Defaults from the spec: MaxHR = 188, RHR = 60 -> reserve = 128.
    private val calc = PulseZoneCalculator(maxHr = 188, rhr = 60)

    @Test
    fun `karvonen thresholds match spec`() {
        // 60 + 0.50 * 128 = 124
        assertEquals(124, calc.threshold(0.50))
        // 60 + 0.60 * 128 = 136
        assertEquals(136, calc.threshold(0.60))
        // 60 + 0.70 * 128 = 149
        assertEquals(149, calc.threshold(0.70))
        // 60 + 0.80 * 128 = 162
        assertEquals(162, calc.threshold(0.80))
        // 60 + 0.90 * 128 = 175
        assertEquals(175, calc.threshold(0.90))
    }

    @Test
    fun `zoneFor maps heart rate into zones`() {
        assertEquals(0, calc.zoneFor(50))
        assertEquals(0, calc.zoneFor(123))
        assertEquals(1, calc.zoneFor(124))
        assertEquals(1, calc.zoneFor(135))
        assertEquals(2, calc.zoneFor(136))
        assertEquals(3, calc.zoneFor(149))
        assertEquals(4, calc.zoneFor(162))
        assertEquals(5, calc.zoneFor(175))
        assertEquals(5, calc.zoneFor(190))
    }

    @Test
    fun `zone bounds are contiguous`() {
        for (zone in 1..4) {
            assertEquals(calc.upperBound(zone) + 1, calc.lowerBound(zone + 1))
            assertTrue(calc.upperBound(zone) >= calc.lowerBound(zone))
        }
        assertEquals(0, calc.lowerBound(0))
        assertEquals(188, calc.upperBound(5))
    }

    // Zone labels live in string resources (values/ and values-en/) and are mapped by
    // UiText, so they are no longer asserted here.
    @Test
    fun `rest ceiling is the first zone start`() {
        assertEquals(124, calc.restCeiling())
        assertEquals(calc.lowerBound(1), calc.restCeiling())
    }

    @Test
    fun `activity level shifts zone boundaries`() {
        val low = PulseZoneCalculator(188, 60, ActivityLevel.LOW)
        val medium = PulseZoneCalculator(188, 60, ActivityLevel.MEDIUM)
        val high = PulseZoneCalculator(188, 60, ActivityLevel.HIGH)

        assertEquals(124, medium.lowerBound(1))
        assertEquals(117, low.lowerBound(1)) // 60 + 0.45 * 128
        assertEquals(130, high.lowerBound(1)) // 60 + 0.55 * 128

        assertTrue(low.lowerBound(1) < medium.lowerBound(1))
        assertTrue(high.lowerBound(1) > medium.lowerBound(1))
    }

    @Test
    fun `tanaka max heart rate estimate`() {
        assertEquals(187, HrSettings.estimateMaxHr(30))
        assertEquals(173, HrSettings.estimateMaxHr(50))
        assertEquals(201, HrSettings.estimateMaxHr(0)) // age is clamped to 10
    }
}
