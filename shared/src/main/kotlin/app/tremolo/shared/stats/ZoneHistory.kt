package app.tremolo.shared.stats

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Which time zone the wearer was in, and when. Tremor follows the clock of the place where
 * someone is, so a measurement keeps the time of day it was taken at. Reading older
 * measurements with the zone the phone is in now would move them by hours after a journey.
 */
class ZoneHistory private constructor(
    /** In order of time. The first also holds for everything before it. */
    val periods: List<Period>,
) {
    /** [zone] applies from [fromMillis] until the next period starts. */
    data class Period(val fromMillis: Long, val zone: ZoneId)

    fun zoneAt(millis: Long): ZoneId = periods.last { it.fromMillis <= millis }.zone

    /** The date and time on the wearer's clock at [millis]. */
    fun local(millis: Long): ZonedDateTime = Instant.ofEpochMilli(millis).atZone(zoneAt(millis))

    fun dateOf(millis: Long): LocalDate = local(millis).toLocalDate()

    /**
     * The moment the wearer's clock showed [time]. When a journey west made it show that
     * twice, the first; when a journey east skipped it, the moment of the change.
     */
    fun millisOf(time: LocalDateTime): Long {
        fun until(i: Int) = periods.getOrNull(i + 1)?.fromMillis ?: Long.MAX_VALUE
        periods.forEachIndexed { i, period ->
            // None when a clock change skips the time in this zone, two when it repeats it.
            period.zone.rules.getValidOffsets(time).map { time.toInstant(it).toEpochMilli() }
                .firstOrNull { it >= period.fromMillis && it < until(i) }?.let { return it }
        }
        // The clock never showed it.
        periods.forEachIndexed { i, period ->
            val at = time.atZone(period.zone).toInstant().toEpochMilli()
            if (at < until(i)) return maxOf(at, period.fromMillis)
        }
        error("the last period has no end")
    }

    /** With [zone] in force from [nowMillis] on; unchanged when it already was. */
    fun changedTo(zone: ZoneId, nowMillis: Long): ZoneHistory =
        if (periods.last().zone == zone) this
        else of(periods.filter { it.fromMillis < nowMillis } + Period(nowMillis, zone))

    /**
     * Says afterwards that the wearer was in [zone] up to [untilMillis]. It takes the place of
     * what was known from the change before that moment; what comes after it stays.
     */
    fun withEarlier(zone: ZoneId, untilMillis: Long): ZoneHistory {
        val index = periods.indexOfLast { it.fromMillis < untilMillis }
        val old = periods[index]
        return of(periods.take(index) + Period(old.fromMillis, zone) + Period(untilMillis, old.zone) + periods.drop(index + 1))
    }

    /** Without the period at [index]; the one after it takes over its time. The last one stays. */
    fun without(index: Int): ZoneHistory {
        if (index !in 0 until periods.lastIndex) return this
        val next = periods[index + 1].copy(fromMillis = periods[index].fromMillis)
        return of(periods.take(index) + next + periods.drop(index + 2))
    }

    /** One line per period, for storage: the start in milliseconds, a space, the zone. */
    fun encode(): String = periods.joinToString("\n") { "${it.fromMillis} ${it.zone.id}" }

    companion object {
        fun of(zone: ZoneId) = ZoneHistory(listOf(Period(Long.MIN_VALUE, zone)))

        private fun of(periods: List<Period>): ZoneHistory {
            val kept = ArrayList<Period>()
            periods.sortedBy { it.fromMillis }.forEach { if (kept.lastOrNull()?.zone != it.zone) kept += it }
            kept[0] = kept[0].copy(fromMillis = Long.MIN_VALUE)
            return ZoneHistory(kept)
        }

        /** Reads what [encode] wrote; null when there is nothing usable in it. */
        fun decode(text: String): ZoneHistory? =
            text.lines().mapNotNull { line ->
                val from = line.substringBefore(' ').toLongOrNull() ?: return@mapNotNull null
                val zone = runCatching { ZoneId.of(line.substringAfter(' ').trim()) }.getOrNull() ?: return@mapNotNull null
                Period(from, zone)
            }.takeIf { it.isNotEmpty() }?.let(::of)
    }
}
