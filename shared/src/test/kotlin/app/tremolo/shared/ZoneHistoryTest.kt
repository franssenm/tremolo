package app.tremolo.shared

import app.tremolo.shared.dsp.TremorAnalyzer
import app.tremolo.shared.stats.DayOwner
import app.tremolo.shared.stats.Sample
import app.tremolo.shared.stats.TrialStatistics
import app.tremolo.shared.stats.ZoneHistory
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ZoneHistoryTest {
    private val home = ZoneId.of("Europe/Amsterdam")
    private val away = ZoneId.of("America/Toronto")
    private val asia = ZoneId.of("Asia/Tokyo")

    private fun at(zone: ZoneId, day: Int, hour: Int) =
        LocalDateTime.of(2026, 12, day, hour, 0).atZone(zone).toInstant().toEpochMilli()

    /** Home until the phone changed at 15:00 in Toronto on the 19th, which is 21:00 at home. */
    private val change = at(away, 19, 15)
    private val trip = ZoneHistory.of(home).changedTo(away, change)

    @Test
    fun measurementsKeepTheClockOfThePlaceTheyWereTaken() {
        assertEquals(14, trip.local(at(home, 10, 14)).hour)
        assertEquals(14, trip.local(at(away, 21, 14)).hour)
        assertEquals(20, trip.local(change - 3_600_000L).hour)
        assertEquals(15, trip.local(change).hour)
    }

    @Test
    fun aJourneyLeavesTheHoursOfAnOlderTrialAlone() {
        val features = TremorAnalyzer.analyze(Synthetic.window())!!
        val samples = (10..12).flatMap { day -> (12..16).map { Sample(at(home, day, it), features) } }
        val before = TrialStatistics.summarize(samples, ZoneHistory.of(home))
        assertEquals(before.byHour, TrialStatistics.summarize(samples, trip).byHour)
        assertEquals(before.byDay, TrialStatistics.summarize(samples, trip).byDay)
    }

    @Test
    fun sameZoneAgainAddsNothing() {
        assertEquals(1, ZoneHistory.of(home).changedTo(home, change).periods.size)
        assertEquals(3, trip.changedTo(home, at(home, 30, 9)).periods.size)
    }

    @Test
    fun anEarlierZoneCanBeAddedAfterwards() {
        // The app was updated while already away, so it knows only that zone.
        val fixed = ZoneHistory.of(away).withEarlier(home, change)
        assertEquals(trip.periods, fixed.periods)
        // A second, older journey leaves the later part alone.
        val older = fixed.withEarlier(asia, at(home, 1, 9))
        assertEquals(listOf(asia, home, away), older.periods.map { it.zone })
        assertEquals(trip.periods, older.without(0).periods)
        assertEquals(listOf(away), fixed.without(0).periods.map { it.zone })
        assertEquals(fixed.periods, fixed.without(1).periods)
    }

    @Test
    fun clockTimesThatOccurTwiceOrNotAtAll() {
        // Going west, 16:00 on the 19th passed at home first.
        assertEquals(at(home, 19, 16), trip.millisOf(LocalDateTime.of(2026, 12, 19, 16, 0)))
        assertEquals(at(away, 19, 22), trip.millisOf(LocalDateTime.of(2026, 12, 19, 22, 0)))
        // Going east, the clock jumps from 09:00 to 15:00.
        val back = ZoneHistory.of(away).changedTo(home, at(home, 28, 15))
        assertEquals(at(home, 28, 15), back.millisOf(LocalDateTime.of(2026, 12, 28, 12, 0)))
    }

    @Test
    fun aTimeSkippedAtHomeButShownAfterAJourneyIsTheOneShown() {
        fun utc(text: String) = Instant.parse(text).toEpochMilli()
        // On 29 March 2026 the clock at home went from 02:00 to 03:00, at 01:00 UTC.
        val zones = ZoneHistory.of(home).changedTo(ZoneId.of("UTC"), utc("2026-03-29T02:00:00Z"))
        assertEquals(utc("2026-03-29T02:30:00Z"), zones.millisOf(LocalDateTime.of(2026, 3, 29, 2, 30)))
        // Without the journey it was never shown; the moment an hour later stands in for it.
        assertEquals(utc("2026-03-29T01:30:00Z"), ZoneHistory.of(home).millisOf(LocalDateTime.of(2026, 3, 29, 2, 30)))
    }

    @Test
    fun ratingOfAnOlderDayStaysWithItsTrial() {
        val day = LocalDate.of(2026, 12, 10)
        val first = DayOwner.Span("first", at(home, 9, 8), at(home, 10, 16))
        val second = DayOwner.Span("second", at(home, 10, 16), at(home, 12, 8))
        assertEquals("first", DayOwner.owner(day, listOf(first, second), trip))
        assertEquals("second", DayOwner.owner(day, listOf(first, second), ZoneHistory.of(away)))
    }

    @Test
    fun survivesStorage() {
        assertEquals(trip.periods, ZoneHistory.decode(trip.encode())!!.periods)
        assertNull(ZoneHistory.decode(""))
        assertNull(ZoneHistory.decode("nonsense"))
        assertEquals(1, ZoneHistory.decode("${Long.MIN_VALUE} Europe/Amsterdam\n5 Not/AZone")!!.periods.size)
    }
}
