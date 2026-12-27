package com.heartrateanalytics.pro.util

import org.junit.Assert.assertEquals
import org.junit.Test

class CadenceTest {

    @Test
    fun `cadence over a 400 m lap`() {
        // 400 m in 2:05 at 197 spm
        assertEquals(197, Cadence.spm(410, 125_000L))
    }

    @Test
    fun `cadence handles an hour long session`() {
        assertEquals(170, Cadence.spm(10_200, 3_600_000L))
    }

    @Test
    fun `empty or zero length segments give zero`() {
        assertEquals(0, Cadence.spm(0, 125_000L))
        assertEquals(0, Cadence.spm(500, 0L))
        assertEquals(0, Cadence.spm(500, -1L))
    }

    @Test
    fun `average delegates to spm`() {
        assertEquals(150, Cadence.average(1500, 600_000L))
    }
}
