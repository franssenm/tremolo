package app.tremolo.bench

import app.tremolo.shared.dsp.MovementContext
import app.tremolo.shared.dsp.TremorAnalyzer
import app.tremolo.shared.stats.Sample
import app.tremolo.shared.stats.SleepClassifier
import app.tremolo.shared.stats.TrialStatistics
import java.time.Instant
import java.time.ZoneId

/**
 * Does the arm-in-use figure follow the arm-still figure? Tremor that is really there should make
 * both go up and down together from one day (or part of a day) to the next; false alarms from
 * everyday movement should not. Finished trials only, all settings together.
 */
class Agree(private val data: Dataset) {
    private class Check(val time: Long, val still: Boolean, val fractions: List<Double>)

    fun run(): String {
        val zone = ZoneId.systemDefault()
        val now = System.currentTimeMillis()
        val finished = data.trials.filter { it.endMillis < now }.map { it.id }.toSet()
        val analysed = data.recordings.filter { it.hasRaw && it.kind == "PASSIVE" && it.trialId in finished }.mapNotNull { rec ->
            val raw = rec.raw() ?: return@mapNotNull null
            val current = TremorAnalyzer.analyze(raw) ?: return@mapNotNull null
            Triple(rec, current, raw)
        }
        val asleep = SleepClassifier.split(analysed.map { Sample(it.first.startMillis, it.second) }).asleep.map { it.timeMillis }.toSet()
        val checks = analysed.filter { (rec, current, _) ->
            rec.startMillis !in asleep && TrialStatistics.isUsable(Sample(rec.startMillis, current)) &&
                (current.context == MovementContext.REST || current.context == MovementContext.ACTIVE)
        }.map { (rec, current, raw) ->
            Check(rec.startMillis, current.context == MovementContext.REST, candidateRules.map { TremorAnalyzer.analyze(raw, it.second)?.tremorFraction ?: 0.0 })
        }
        fun at(c: Check) = Instant.ofEpochMilli(c.time).atZone(zone)
        fun part(c: Check) = when (at(c).hour) { in 0..11 -> 0; in 12..16 -> 1; in 17..19 -> 2; else -> 3 }

        class Cell(val part: Int, val still: Double, val inUse: List<Double>)
        fun cells(key: (Check) -> Any, minimum: Int) = checks.groupBy(key).values.mapNotNull { list ->
            val still = list.filter { it.still }
            val use = list.filter { !it.still }
            if (still.size < minimum || use.size < minimum) return@mapNotNull null
            Cell(part(list[0]), 100 * still.map { it.fractions[0] }.average(), candidateRules.indices.map { i -> 100 * use.map { it.fractions[i] }.average() })
        }

        val text = StringBuilder()
        text.appendLine("# Does the arm-in-use figure follow the arm-still figure?").appendLine()
        text.appendLine("${checks.size} usable hidden checks while awake, from finished trials, all settings together. The arm-still figure is always the one from the current rules. 1.0 = the two move together perfectly, 0 = unrelated.").appendLine()

        val days = cells({ at(it).toLocalDate() }, 8)
        text.appendLine("## Per day (${days.size} days with at least 8 checks of each kind)").appendLine()
        text.append(
            table(
                listOf("Rule for arm in use", "Agreement (Pearson)", "Agreement by rank (Spearman)", "Average arm-in-use figure", "Day-to-day spread (SD, points)"),
                candidateRules.indices.map { i ->
                    val use = days.map { it.inUse[i] }
                    listOf(candidateRules[i].first, Stats.pearson(days.map { it.still }, use).f(2), Stats.spearman(days.map { it.still }, use).f(2), use.average().f(1) + "%", Stats.sd(use).f(1))
                },
            ),
        )
        text.appendLine()

        val blocks = cells({ at(it).toLocalDate() to part(it) }, 5)
        text.appendLine("## Per day and part of the day (${blocks.size} blocks with at least 5 checks of each kind)").appendLine()
        text.appendLine("The usual level of each part of the day is taken off first, so that the afternoon-evening difference does not create agreement by itself.").appendLine()
        val stillMean = blocks.groupBy { it.part }.mapValues { e -> e.value.map { it.still }.average() }
        text.append(
            table(
                listOf("Rule for arm in use", "Agreement (Pearson)", "Agreement by rank (Spearman)"),
                candidateRules.indices.map { i ->
                    val useMean = blocks.groupBy { it.part }.mapValues { e -> e.value.map { it.inUse[i] }.average() }
                    val a = blocks.map { it.still - stillMean.getValue(it.part) }
                    val b = blocks.map { it.inUse[i] - useMean.getValue(it.part) }
                    listOf(candidateRules[i].first, Stats.pearson(a, b).f(2), Stats.spearman(a, b).f(2))
                },
            ),
        )
        return text.toString()
    }
}
