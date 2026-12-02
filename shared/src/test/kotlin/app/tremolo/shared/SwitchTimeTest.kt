package app.tremolo.shared

import app.tremolo.shared.stats.SwitchTime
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

    @Test
    fun midnightIsTheStartOfToday() {
        assertEquals(at(2, 0, 0), SwitchTime.resolve(0, at(2, 0, 10), zone))
    }
}
