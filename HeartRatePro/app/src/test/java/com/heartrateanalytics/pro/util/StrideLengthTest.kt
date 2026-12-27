package com.heartrateanalytics.pro.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StrideLengthTest {

    private fun sample(distance: Int, steps: Int, cadence: Int = 0) =
        StrideLength.Sample(distance, steps, cadence)

    @Test
    fun `single calibration gives known step length`() {
        // 400 m in 520 steps -> 0.769 m per step
        val model = StrideLength.model(listOf(sample(400, 520, 176)))!!
        assertEquals(1, model.samples)
        assertEquals(0.769, model.stepLength, 0.001)
        assertEquals(0.0, model.spread, 0.0)
        assertEquals(769, model.distanceMeters(1000))
    }

    @Test
    fun `weighted mean favours the longer run`() {
        val model = StrideLength.model(
            listOf(sample(400, 500, 170), sample(5000, 6000, 172))
        )!!
        // 5400 m / 6500 steps
        assertEquals(0.831, model.stepLength, 0.001)
        assertEquals(831, model.distanceMeters(1000))
    }

    @Test
    fun `impossible runs are ignored`() {
        val model = StrideLength.model(
            listOf(
                sample(400, 500, 170),      // fine
                sample(400, 40, 170),       // 10 m per step — a broken count
                sample(400, 5000, 170)      // 8 cm per step — someone drove a car
            )
        )!!
        assertEquals(1, model.samples)
        assertEquals(0.8, model.stepLength, 0.001)
    }

    @Test
    fun `no usable runs gives no model`() {
        assertNull(StrideLength.model(emptyList()))
        assertNull(StrideLength.model(listOf(sample(400, 10))))
    }

    @Test
    fun `cadence model is fitted when runs differ in pace`() {
        // step length grows with cadence: 0.75 m at 160 spm, 0.95 m at 200 spm
        val samples = listOf(
            sample(1200, 1600, 160),
            sample(1400, 1600, 180),
            sample(1520, 1600, 200)
        )
        val model = StrideLength.model(samples)!!
        assertTrue("expected a cadence model", model.usesCadence)
        assertTrue(model.slopePerSpm > 0.0)
        // 180 spm sits in the middle of the fitted line
        assertEquals(0.85, model.stepLengthFor(180), 0.03)
    }

    @Test
    fun `similar cadences fall back to a flat model`() {
        val samples = listOf(
            sample(1200, 1600, 178),
            sample(1210, 1600, 179),
            sample(1195, 1600, 178)
        )
        val model = StrideLength.model(samples)!!
        assertTrue(!model.usesCadence)
        assertEquals(model.stepLength, model.stepLengthFor(150), 0.0001)
    }

    @Test
    fun `confidence needs three runs and a tight spread`() {
        val tight = StrideLength.model(
            listOf(sample(400, 500, 170), sample(400, 505, 170), sample(400, 498, 170))
        )!!
        assertTrue(tight.isConfident)
        val loose = StrideLength.model(
            listOf(sample(400, 400, 170), sample(400, 560, 170), sample(400, 500, 170))
        )!!
        assertTrue(!loose.isConfident)
    }
}
