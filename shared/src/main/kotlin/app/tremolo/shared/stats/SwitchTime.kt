package app.tremolo.shared.stats

import java.time.Instant
import java.time.ZoneId

/**
 * Turns the clock time a patient names for a switch of their stimulation ("at twelve") into
 * a moment. A switch that is being recorded has already happened, so it is the most recent
 * moment with that time on the clock.
 */
object SwitchTime {
    /** The latest moment at or before [nowMillis] at which the clock showed [minuteOfDay]. */
    fun resolve(minuteOfDay: Int, nowMillis: Long, zone: ZoneId): Long {
        val today = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
        fun on(daysBack: Long) = today.minusDays(daysBack)
            .atTime(minuteOfDay / 60 % 24, minuteOfDay % 60).atZone(zone).toInstant().toEpochMilli()
        return on(0).takeIf { it <= nowMillis } ?: on(1)
    }
}
