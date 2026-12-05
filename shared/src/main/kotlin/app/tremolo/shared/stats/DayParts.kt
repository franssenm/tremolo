package app.tremolo.shared.stats

import java.time.Instant
import java.time.ZoneId

/**
 * Parts of the waking day. Tremor follows the clock: in the recordings this was built on it
 * was high through the afternoon and low late in the evening, on every setting. Comparing
 * settings within one part of the day keeps that pattern out of the comparison.
 */
enum class DayPart(val title: String, val hours: IntRange) {
    MORNING("Morning (8–12)", 8..11),
    AFTERNOON("Afternoon (12–17)", 12..16),
    EARLY_EVENING("Early evening (17–20)", 17..19),
    LATE_EVENING("Late evening (20–24)", 20..23),
}

/**
 * Two settings within one part of the day; a side is null when it has no usable measurements
 * there. With [tooFewDays] the figures are there but no verdict is given.
 */
data class DayPartRow(
    val part: DayPart, val a: GroupSummary?, val b: GroupSummary?, val verdict: Verdict, val tooFewDays: Boolean = false,
)

object DayParts {
    /**
     * Looking at several parts of the day gives chance several goes at producing a difference,
     * so each part has to pass a stricter test: together they are wrong about as often as the
     * single whole-day comparison is.
     */
    private val CONFIDENCE = 1 - 0.05 / DayPart.entries.size

    /**
     * How much days differ cannot be learned from one or two of them, and without that a
     * difference between settings cannot be told from a difference between days.
     */
    const val MIN_DAYS = 3

    /** Time with tremor of [a] and [b] per part of the day. */
    fun compare(a: List<Sample>, b: List<Sample>, zone: ZoneId, seed: Int = 42): List<DayPartRow> =
        DayPart.entries.map { part ->
            fun within(samples: List<Sample>) = samples.filter {
                TrialStatistics.isUsable(it) && Instant.ofEpochMilli(it.timeMillis).atZone(zone).hour in part.hours
            }
            val inA = within(a)
            val inB = within(b)
            fun days(samples: List<Sample>) =
                samples.map { Instant.ofEpochMilli(it.timeMillis).atZone(zone).toLocalDate() }.distinct().size
            val verdict = TrialStatistics.compare(inA, inB, seed, zone, CONFIDENCE).tremorTime.verdict
            val tooFewDays = verdict != Verdict.NOT_ENOUGH_DATA && minOf(days(inA), days(inB)) < MIN_DAYS
            DayPartRow(
                part,
                inA.takeIf { it.isNotEmpty() }?.let(TrialStatistics::group),
                inB.takeIf { it.isNotEmpty() }?.let(TrialStatistics::group),
                if (tooFewDays) Verdict.NOT_ENOUGH_DATA else verdict,
                tooFewDays,
            )
        }
}
