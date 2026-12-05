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

/** Two settings within one part of the day; a side is null when it has no usable measurements there. */
data class DayPartRow(val part: DayPart, val a: GroupSummary?, val b: GroupSummary?, val verdict: Verdict)

object DayParts {
    /**
     * Looking at several parts of the day gives chance several goes at producing a difference,
     * so each part has to pass a stricter test: together they are wrong about as often as the
     * single whole-day comparison is.
     */
    private val CONFIDENCE = 1 - 0.05 / DayPart.entries.size

    /** Time with tremor of [a] and [b] per part of the day. */
    fun compare(a: List<Sample>, b: List<Sample>, zone: ZoneId, seed: Int = 42): List<DayPartRow> =
        DayPart.entries.map { part ->
            fun within(samples: List<Sample>) = samples.filter {
                TrialStatistics.isUsable(it) && Instant.ofEpochMilli(it.timeMillis).atZone(zone).hour in part.hours
            }
            val inA = within(a)
            val inB = within(b)
            DayPartRow(
                part,
                inA.takeIf { it.isNotEmpty() }?.let(TrialStatistics::group),
                inB.takeIf { it.isNotEmpty() }?.let(TrialStatistics::group),
                TrialStatistics.compare(inA, inB, seed, zone, CONFIDENCE).tremorTime.verdict,
            )
        }
}
