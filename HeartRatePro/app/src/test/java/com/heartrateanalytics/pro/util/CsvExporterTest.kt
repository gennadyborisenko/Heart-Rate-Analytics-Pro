package com.heartrateanalytics.pro.util

import com.heartrateanalytics.pro.data.HeartRateRecord
import com.heartrateanalytics.pro.data.LapEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CsvExporterTest {

    private fun lap(
        number: Int,
        elapsedMs: Long,
        splitMs: Long,
        avgHr: Int,
        steps: Int = 0,
        cadenceSpm: Int = 0
    ) = LapEntity(
        sessionId = 1,
        number = number,
        timestamp = 1_000_000L + elapsedMs,
        elapsedMs = elapsedMs,
        splitMs = splitMs,
        distanceMeters = 400 * number,
        avgHr = avgHr,
        steps = steps,
        cadenceSpm = cadenceSpm
    )

    @Test
    fun `laps csv has header and one row per lap`() {
        val csv = CsvExporter.buildLapsCsv(
            listOf(
                lap(1, elapsedMs = 125_000L, splitMs = 125_000L, avgHr = 132, steps = 410, cadenceSpm = 197),
                lap(2, elapsedMs = 243_000L, splitMs = 118_000L, avgHr = 141, steps = 362, cadenceSpm = 184)
            )
        )
        val lines = csv.trim().lines()
        assertEquals("Lap,Elapsed,Split,DistanceMeters,AvgHr,Steps,Cadence", lines[0])
        assertEquals(3, lines.size)
        assertEquals("1,02:05,02:05,400,132,410,197", lines[1])
        assertEquals("2,04:03,01:58,800,141,362,184", lines[2])
    }

    @Test
    fun `kcal estimate follows zone MET values`() {
        // 100 samples, one second apart, zone 3 (8.5 MET), 70 kg -> ~16.5 kcal
        val records = (0 until 100).map {
            HeartRateRecord(sessionId = 1, timestamp = it * 1000L, heartRate = 150, zone = 3)
        }
        val kcal = CsvExporter.estimatedKcal(records, 70)
        assertTrue("expected ~16 kcal, got $kcal", kcal in 15..17)
    }
}
