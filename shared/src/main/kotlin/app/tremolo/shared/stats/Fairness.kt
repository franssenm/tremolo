package app.tremolo.shared.stats

import app.tremolo.shared.dsp.MovementContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.roundToInt

/** Whether two sets of measurements were taken under conditions alike enough to compare. */
data class FairnessCheck(
    /** Plain-language reasons a difference may come from the circumstances, not the setting. */
    val concerns: List<String>,
    /**
     * What happens to the difference in time with tremor when both settings are compared
     * only within the same time of day and activity. Null when there was nothing to correct
     * for, or too little data to say.
     */
    val matchedNote: String? = null,
) {
    val fair: Boolean get() = concerns.isEmpty()
}

/**
 * Tremor changes with the time of day and with what the arm is doing. If one setting happened
 * to be measured mostly in quiet evenings and the other on busy mornings, the settings can
 * look different without being different. This looks for such imbalances.
 */
object Fairness {
    /** Shares that differ by at least this many percentage points count as an imbalance. */
    const val SHARE_GAP = 20.0

    /** Fewer days than this cannot show how much one day differs from the next. */
    const val MIN_DAYS = 3

    /** Measurements within this span count as one day of measuring, with some slack for a late end. */
    const val ONE_DAY_MILLIS = 30 * 3_600_000L

    /** A group (time of day and activity) needs this many measurements on both sides to be matched. */
    const val MIN_PER_GROUP = 5

    private val DAY_PARTS = listOf("at night", "in the morning", "in the afternoon", "in the evening")

    /** [kindsA] and [kindsB] say what kind of day ([DayKind]) each date was, where the user told. */
    fun check(
        a: List<Sample>, b: List<Sample>, labelA: String, labelB: String, zone: ZoneId,
        kindsA: Map<LocalDate, String> = emptyMap(), kindsB: Map<LocalDate, String> = emptyMap(),
    ): FairnessCheck {
        val ua = a.filter(TrialStatistics::isUsable)
        val ub = b.filter(TrialStatistics::isUsable)
        // Without enough on both sides there is nothing to call fair.
        val tooFew = listOf(labelA to ua, labelB to ub).filter { it.second.size < TrialStatistics.MIN_SAMPLES_TO_COMPARE }
        if (tooFew.isNotEmpty()) {
            return FairnessCheck(
                tooFew.map { (label, samples) ->
                    "$label has too few usable measurements (${samples.size}) to say whether the comparison is fair."
                },
            )
        }

        fun hour(sample: Sample) = Instant.ofEpochMilli(sample.timeMillis).atZone(zone).hour
        fun dayPart(sample: Sample) = hour(sample) / 6
        fun days(samples: List<Sample>) =
            samples.map { Instant.ofEpochMilli(it.timeMillis).atZone(zone).toLocalDate() }.distinct().size
        fun share(samples: List<Sample>, test: (Sample) -> Boolean) = 100.0 * samples.count(test) / samples.size

        val concerns = ArrayList<String>()
        var imbalanced = false

        // The part of the day where the two differ most.
        val worstPart = DAY_PARTS.indices.maxByOrNull { part ->
            abs(share(ua) { dayPart(it) == part } - share(ub) { dayPart(it) == part })
        }!!
        val partA = share(ua) { dayPart(it) == worstPart }
        val partB = share(ub) { dayPart(it) == worstPart }
        if (abs(partA - partB) >= SHARE_GAP) {
            imbalanced = true
            val (more, moreShare, less, lessShare) =
                if (partA > partB) Four(labelA, partA, labelB, partB) else Four(labelB, partB, labelA, partA)
            concerns += "The time of day differs: ${moreShare.roundToInt()}% of the measurements of $more were " +
                "taken ${DAY_PARTS[worstPart]}, against ${lessShare.roundToInt()}% for $less."
        }

        val restA = share(ua) { it.features.context == MovementContext.REST }
        val restB = share(ub) { it.features.context == MovementContext.REST }
        if (abs(restA - restB) >= SHARE_GAP) {
            imbalanced = true
            val (more, moreShare, less, lessShare) =
                if (restA > restB) Four(labelA, restA, labelB, restB) else Four(labelB, restB, labelA, restA)
            concerns += "The activity differs: with $more the arm was at rest in ${moreShare.roundToInt()}% of " +
                "the measurements, against ${lessShare.roundToInt()}% with $less."
        }

        // Only judged when the kind of day is known for most measurements on both sides.
        val knownA = ua.filter { DayKind.of(it, kindsA, zone) != null }
        val knownB = ub.filter { DayKind.of(it, kindsB, zone) != null }
        if (knownA.size * 2 >= ua.size && knownB.size * 2 >= ub.size) {
            val worstKind = DayKind.ALL.maxByOrNull { kind ->
                abs(share(knownA) { DayKind.of(it, kindsA, zone) == kind } - share(knownB) { DayKind.of(it, kindsB, zone) == kind })
            }!!
            val kindA = share(knownA) { DayKind.of(it, kindsA, zone) == worstKind }
            val kindB = share(knownB) { DayKind.of(it, kindsB, zone) == worstKind }
            if (abs(kindA - kindB) >= SHARE_GAP) {
                val (more, moreShare, less, lessShare) =
                    if (kindA > kindB) Four(labelA, kindA, labelB, kindB) else Four(labelB, kindB, labelA, kindA)
                concerns += "The kind of day differs: ${moreShare.roundToInt()}% of the measurements of $more were " +
                    "taken ${DayKind.phrase(worstKind)}, against ${lessShare.roundToInt()}% for $less."
            }
        }

        // A trial of 24 hours touches two dates but is still one day of measuring.
        fun aboutOneDay(samples: List<Sample>) =
            samples.maxOf { it.timeMillis } - samples.minOf { it.timeMillis } <= ONE_DAY_MILLIS
        if (aboutOneDay(ua) && aboutOneDay(ub)) {
            concerns += "$labelA and $labelB each cover only about one day, so an unusual day can explain a difference."
        } else {
            listOf(labelA to ua, labelB to ub).forEach { (label, samples) ->
                val count = days(samples)
                if (aboutOneDay(samples)) {
                    concerns += "$label covers only about one day, so an unusual day can explain a difference."
                } else if (count < MIN_DAYS) {
                    concerns += "$label was measured on only $count days, so an unusual day can explain a difference."
                }
            }
        }

        val note = if (imbalanced && minOf(ua.size, ub.size) >= TrialStatistics.MIN_SAMPLES_TO_COMPARE) {
            matchedNote(ua, ub) { dayPart(it) * 2 + if (it.features.context == MovementContext.REST) 0 else 1 }
        } else {
            null
        }
        return FairnessCheck(concerns, note)
    }

    /**
     * Compares the two only inside groups both have enough of, weighting each group the same
     * for both, and says whether the difference in time with tremor survives that.
     */
    private fun matchedNote(a: List<Sample>, b: List<Sample>, group: (Sample) -> Int): String {
        fun tremorPct(samples: List<Sample>) = samples.map { it.features.tremorFraction * 100.0 }.average()
        val groupsA = a.groupBy(group)
        val groupsB = b.groupBy(group)
        var weightSum = 0.0
        var weighted = 0.0
        for ((key, inA) in groupsA) {
            val inB = groupsB[key] ?: continue
            if (inA.size < MIN_PER_GROUP || inB.size < MIN_PER_GROUP) continue
            val weight = (inA.size.toDouble() / a.size + inB.size.toDouble() / b.size) / 2
            weightSum += weight
            weighted += weight * (tremorPct(inA) - tremorPct(inB))
        }
        if (weightSum < 0.5) {
            return "The circumstances overlap too little to correct for this, so treat the comparison with caution."
        }
        val raw = tremorPct(a) - tremorPct(b)
        val matched = weighted / weightSum
        val rawPoints = abs(raw).roundToInt()
        val matchedPoints = abs(matched).roundToInt()
        return when {
            rawPoints == 0 && matchedPoints == 0 ->
                "Compared only within the same time of day and activity, there is still no difference in time with tremor."
            rawPoints == 0 ->
                "Compared only within the same time of day and activity, a difference in time with tremor of " +
                    "$matchedPoints percentage points appears. The circumstances may have hidden it."
            raw * matched < 0 && matchedPoints >= 1 ->
                "Compared only within the same time of day and activity, the difference in time with tremor " +
                    "turns around. The circumstances may explain the result."
            abs(matched) < 0.5 * abs(raw) ->
                "Compared only within the same time of day and activity, the difference in time with tremor " +
                    "shrinks from $rawPoints to $matchedPoints percentage points. The circumstances may explain much of it."
            abs(matched) >= 2 * abs(raw) ->
                "Compared only within the same time of day and activity, the difference in time with tremor " +
                    "grows from $rawPoints to $matchedPoints percentage points. The circumstances may have hidden part of it."
            else ->
                "Compared only within the same time of day and activity, the difference in time with tremor " +
                    "stays about the same ($matchedPoints percentage points), so the circumstances probably do not explain it."
        }
    }

    private data class Four(val more: String, val moreShare: Double, val less: String, val lessShare: Double)
}
