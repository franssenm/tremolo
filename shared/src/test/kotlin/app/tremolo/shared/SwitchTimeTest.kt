package app.tremolo.shared

import app.tremolo.shared.stats.SwitchTime
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test

class SwitchTimeTest {
    private val zone = ZoneId.of("Europe/Amsterdam")

    private fun at(day: Int, hour: Int, minute: Int) =
        LocalDateTime.of(2026, 12, day, hour, minute).atZone(zone).toInstant().toEpochMilli()

    @Test
    fun aTimeEarlierTodayIsToday() {
        assertEquals(at(2, 12, 0), SwitchTime.resolve(12 * 60, at(2, 15, 40), zone))
    }

    @Test
    fun theTimeOfThisVeryMomentIsNow() {
        assertEquals(at(2, 15, 30), SwitchTime.resolve(15 * 60 + 30, at(2, 15, 30), zone))
    }

    @Test
    fun aTimeStillToComeTodayWasYesterday() {
        assertEquals(at(1, 22, 30), SwitchTime.resolve(22 * 60 + 30, at(2, 9, 0), zone))
    }

    private fun utc(text: String) = Instant.parse(text).toEpochMilli()

    @Test
    fun aTimeTheClockShowedTwiceIsTheLatestThatHasPassed() {
        // On 25 October 2026 the clock went from 03:00 back to 02:00, so 02:30 came twice.
        assertEquals(utc("2026-10-25T01:30:00Z"), SwitchTime.resolve(2 * 60 + 30, utc("2026-10-25T02:00:00Z"), zone))
        assertEquals(utc("2026-10-25T00:30:00Z"), SwitchTime.resolve(2 * 60 + 30, utc("2026-10-25T01:10:00Z"), zone))
    }

    @Test
    fun aTimeTheClockSkippedTodayWasYesterday() {
        // On 29 March 2026 the clock went from 02:00 to 03:00.
        assertEquals(utc("2026-03-28T01:30:00Z"), SwitchTime.resolve(2 * 60 + 30, utc("2026-03-29T10:00:00Z"), zone))
    }

    @Test
    fun midnightIsTheStartOfToday() {
        assertEquals(at(2, 0, 0), SwitchTime.resolve(0, at(2, 0, 10), zone))
    }
}
