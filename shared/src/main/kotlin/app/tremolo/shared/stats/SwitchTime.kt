package app.tremolo.shared.stats

import java.time.Instant
import java.time.ZoneId

/**
 * Turns the clock time a patient names for a switch of their stimulation ("at twelve") into
 * a moment. A switch that is being recorded has already happened, so it is the most recent
 * moment with that time on the clock.
 */
object SwitchTime {
    /**
     * The latest moment at or before [nowMillis] at which the clock showed [minuteOfDay]. When
     * the clock goes back it shows some times twice, and the second one counts once it has
     * passed; when it goes forward it skips some, and those are looked for on an earlier day.
     */
    fun resolve(minuteOfDay: Int, nowMillis: Long, zone: ZoneId): Long {
        val today = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
        // From tomorrow, which a clock set back over midnight has already shown, to three days
        // ago, in case both a day and the time on the day before it were skipped.
        return (-1L..3L).flatMap { daysBack ->
            val time = today.minusDays(daysBack).atTime(minuteOfDay / 60 % 24, minuteOfDay % 60)
            zone.rules.getValidOffsets(time).map { time.toInstant(it).toEpochMilli() }
        }.filter { it <= nowMillis }.max()
    }
}
