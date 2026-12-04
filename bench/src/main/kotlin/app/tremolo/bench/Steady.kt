package app.tremolo.bench

import app.tremolo.shared.dsp.MovementContext
import app.tremolo.shared.dsp.TremorAnalyzer
import app.tremolo.shared.dsp.WindowFeatures
import app.tremolo.shared.stats.Sample
import app.tremolo.shared.stats.SleepClassifier
import app.tremolo.shared.stats.TrialStatistics
import java.time.Instant
import java.time.ZoneId
import java.util.Random
import kotlin.math.sqrt

/** Is time with tremor steadier from day to day when only checks with the arm still are counted? */
class Steady(private val data: Dataset) {
    private class Check(val time: Long, val features: WindowFeatures)

    fun run(): String {
        val text = StringBuilder()
        val zone = ZoneId.systemDefault()
        // The setting with the most finished trials; a running trial is never shown.
        val now = System.currentTimeMillis()
        val finished = data.trials.filter { it.endMillis < now }
        val label = finished.groupingBy { it.label }.eachCount().maxByOrNull { it.value }?.key ?: return "No finished trials."
        val ids = finished.filter { it.label == label }.map { it.id }.toSet()
        val passive = data.recordings.filter { it.hasRaw && it.kind == "PASSIVE" && it.trialId in ids }.mapNotNull { rec ->
            val raw = rec.raw() ?: return@mapNotNull null
            TremorAnalyzer.analyze(raw)?.let { Check(rec.startMillis, it) }
        }
        val asleep = SleepClassifier.split(passive.map { Sample(it.time, it.features) }).asleep.map { it.timeMillis }.toSet()
        val usable = passive.filter { it.time !in asleep && TrialStatistics.isUsable(Sample(it.time, it.features)) }
        val days = usable.groupBy { Instant.ofEpochMilli(it.time).atZone(zone).toLocalDate() }.filter { it.value.size >= 50 }.toSortedMap()

        val measures: List<Pair<String, (Check) -> Boolean>> = listOf(
            "All usable checks" to { _ -> true },
            "Arm still only" to { c -> c.features.context == MovementContext.REST },
            "Arm in use only" to { c -> c.features.context == MovementContext.ACTIVE },
        )
        text.appendLine("# Is the arm-still figure steadier from day to day?").appendLine()
        text.appendLine("Setting \"$label\", ${days.size} days, finished trials only. Time with tremor per day:").appendLine()
        val perDay = measures.map { (_, keep) -> days.values.map { list -> list.filter(keep) } }
        text.append(
            table(
                listOf("Day") + measures.flatMap { listOf(it.first + ": checks", "time with tremor") },
                days.keys.mapIndexed { d, date ->
                    listOf(date.toString()) + measures.indices.flatMap { m ->
                        val list = perDay[m][d]
                        listOf(list.size.toString(), if (list.isEmpty()) "n/a" else (100 * list.map { it.features.tremorFraction }.average()).f(1) + "%")
                    }
                },
            ),
        )
        text.appendLine()
        val random = Random(3)
        text.append(
            table(
                listOf("Measure", "Mean", "Day-to-day spread (SD)", "Spread as share of the mean", "Spread expected from the number of checks alone", "Smallest relative change that stands out, 3 days per setting", "Same, 7 days"),
                measures.indices.map { m ->
                    val lists = perDay[m].filter { it.isNotEmpty() }
                    val values = lists.map { list -> 100 * list.map { it.features.tremorFraction }.average() }
                    val mean = values.average()
                    val sd = Stats.sd(values)
                    // What a day's figure would vary by if the same checks were drawn again at random.
                    val sampling = sqrt(lists.map { list ->
                        val draws = (1..300).map { 100 * List(list.size) { list[random.nextInt(list.size)].features.tremorFraction }.average() }
                        Stats.sd(draws).let { it * it }
                    }.average())
                    fun mdc(n: Int) = (100 * 1.96 * sqrt(2.0) * sd / sqrt(n.toDouble()) / mean).f(0) + "%"
                    listOf(measures[m].first, mean.f(1) + "%", sd.f(1) + " points", (100 * sd / mean).f(0) + "%", sampling.f(1) + " points", mdc(3), mdc(7))
                },
            ),
        )
        return text.toString()
    }
}
