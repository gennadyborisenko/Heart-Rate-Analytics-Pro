package com.heartrateanalytics.pro.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class TrainingFilesTest {

    private fun timestamp(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long =
        Calendar.getInstance().apply {
            set(year, month, day, hour, minute, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

    @Test
    fun `base name follows train user date number`() {
        val ts = timestamp(2026, Calendar.DECEMBER, 22, 7, 30)
        assertEquals("train_Гена_2026-12-22_1", TrainingFiles.baseName("Гена", ts, 1))
        assertEquals("train_Гена_2026-12-22_3", TrainingFiles.baseName("Гена", ts, 3))
    }

    @Test
    fun `file names keep the base and add suffix`() {
        val base = "train_Gena_2026-12-22_2"
        assertEquals("train_Gena_2026-12-22_2.csv", TrainingFiles.samplesFileName(base))
        assertEquals("train_Gena_2026-12-22_2_laps.csv", TrainingFiles.lapsFileName(base))
    }

    @Test
    fun `user name is sanitised for file systems`() {
        assertEquals("Gena", TrainingFiles.sanitize("  Gena  "))
        assertEquals("Gena_B", TrainingFiles.sanitize("Gena B"))
        assertEquals("a_b_c", TrainingFiles.sanitize("a/b:c"))
        assertEquals("user", TrainingFiles.sanitize("   "))
        assertEquals("user", TrainingFiles.sanitize("///"))
        assertEquals(24, TrainingFiles.sanitize("A".repeat(60)).length)
    }

    @Test
    fun `number is at least one`() {
        assertEquals(1, 0.coerceAtLeast(1))
        assertTrue(TrainingFiles.baseName("", 0L, 0).endsWith("_1"))
    }

    @Test
    fun `start of day is midnight of the same date`() {
        val ts = timestamp(2026, Calendar.DECEMBER, 22, 23, 59)
        val dayStart = TrainingFiles.startOfDay(ts)
        assertEquals("2026-12-22", TrainingFiles.datePart(dayStart))
        assertTrue(dayStart <= ts)
    }
}
