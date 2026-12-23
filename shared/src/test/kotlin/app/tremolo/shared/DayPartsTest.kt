package app.tremolo.shared

import app.tremolo.shared.dsp.MovementContext
import app.tremolo.shared.dsp.WindowFeatures
import app.tremolo.shared.stats.DayPart
import app.tremolo.shared.stats.DayParts
import app.tremolo.shared.stats.Sample
import app.tremolo.shared.stats.Verdict
import java.time.ZoneOffset
import app.tremolo.shared.stats.ZoneHistory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DayPartsTest {
    private val zone = ZoneHistory.of(ZoneOffset.UTC)
    private val hourMillis = 3_600_000L

    private fun sample(day: Int, hour: Int, fraction: Double, context: MovementContext = MovementContext.REST) = Sample(
        day * 24 * hourMillis + hour * hourMillis,
        WindowFeatures(
            durationSeconds = 20.0,
            dominantFreqHz = 5.0,
            tremorRmsDegPerSec = 3.0,
            peakRatio = 0.8,
            lowFreqRmsDegPerSec = 1.0,
            accelTremorRmsMg = 1.0,
            tremorFraction = fraction,
            tremorRmsWhenPresent = 3.0,
            context = context,
            tremorDetected = fraction >= 0.3,
        ),
    )

    /** Ten measurements in each of [hours] on each of [days]; tremor depends only on the hour. */
    private fun trial(days: IntRange, hours: List<Int>, tremorAt: (Int) -> Double) =
        days.flatMap { day -> hours.flatMap { hour -> List(10) { sample(day, hour, tremorAt(hour)) } } }

    @Test
    fun `a difference in one part of the day shows in that part only`() {
        val hours = listOf(9, 14, 18, 21)
        val a = trial(0..3, hours) { if (it == 14) 0.2 else 0.4 }
        val b = trial(10..13, hours) { 0.4 }
        val rows = DayParts.compare(a, b, zone).associateBy { it.part }
        assertEquals(Verdict.A_BETTER, rows.getValue(DayPart.AFTERNOON).verdict)
        assertEquals(20.0, rows.getValue(DayPart.AFTERNOON).a!!.tremorTimePct, 1e-9)
        assertEquals(40.0, rows.getValue(DayPart.AFTERNOON).b!!.tremorTimePct, 1e-9)
        listOf(DayPart.MORNING, DayPart.EARLY_EVENING, DayPart.LATE_EVENING).forEach {
            assertEquals(it.name, Verdict.NO_CLEAR_DIFFERENCE, rows.getValue(it).verdict)
        }
    }

    @Test
    fun `a part without enough measurements is not judged`() {
        val a = trial(0..3, listOf(9, 14)) { 0.2 }
        val b = trial(10..13, listOf(14)) { 0.4 }
        val rows = DayParts.compare(a, b, zone).associateBy { it.part }
        assertEquals(Verdict.NOT_ENOUGH_DATA, rows.getValue(DayPart.MORNING).verdict)
        assertNull(rows.getValue(DayPart.MORNING).b)
        assertEquals(Verdict.A_BETTER, rows.getValue(DayPart.AFTERNOON).verdict)
    }

    @Test
    fun `two days in a part of the day give figures but no verdict`() {
        // Enough measurements on both sides, so only the number of days stands in the way.
        val a = trial(0..3, listOf(13, 14)) { 0.2 }
        val b = trial(10..11, listOf(13, 14)) { 0.4 }
        val row = DayParts.compare(a, b, zone).first { it.part == DayPart.AFTERNOON }
        assertEquals(Verdict.NOT_ENOUGH_DATA, row.verdict)
        assertEquals(true, row.tooFewDays)
        assertEquals(40.0, row.b!!.tremorTimePct, 1e-9)
    }

    @Test
    fun `night hours and walking are left out`() {
        val a = trial(0..3, listOf(3, 14)) { 0.2 } + List(50) { sample(1, 14, 0.9, MovementContext.WALKING) }
        val b = trial(10..13, listOf(14)) { 0.2 }
        val rows = DayParts.compare(a, b, zone)
        assertEquals(40, rows.sumOf { it.a?.count ?: 0 })
        assertEquals(20.0, rows.first { it.part == DayPart.AFTERNOON }.a!!.tremorTimePct, 1e-9)
    }
}
