package app.tremolo.bench

import app.tremolo.shared.dsp.AnalyzerParams
import app.tremolo.shared.dsp.MovementContext
import app.tremolo.shared.dsp.TremorAnalyzer
import app.tremolo.shared.dsp.WindowFeatures
import app.tremolo.shared.stats.Sample
import app.tremolo.shared.stats.SleepClassifier
import app.tremolo.shared.stats.TrialStatistics
import java.time.Instant
import java.time.ZoneId
import kotlin.math.sqrt

/** Finished settings side by side, per part of the day. A running trial is never shown. */
class Settings(private val data: Dataset, private val params: AnalyzerParams = AnalyzerParams(), private val rule: String? = null) {
    private class Check(val time: Long, val setting: String, val features: WindowFeatures)

    fun run(): String {
        val text = StringBuilder()
        val zone = ZoneId.systemDefault()
        val now = System.currentTimeMillis()
        val finished = data.trials.filter { it.endMillis < now }.associateBy { it.id }
        val passive = data.recordings.filter { it.hasRaw && it.kind == "PASSIVE" && it.trialId in finished.keys }.mapNotNull { rec ->
            val raw = rec.raw() ?: return@mapNotNull null
            TremorAnalyzer.analyze(raw, params)?.let { Check(rec.startMillis, finished.getValue(rec.trialId!!).label, it) }
        }
        val asleep = SleepClassifier.split(passive.map { Sample(it.time, it.features) }).asleep.map { it.timeMillis }.toSet()
        val usable = passive.filter { it.time !in asleep && TrialStatistics.isUsable(Sample(it.time, it.features)) }
        fun at(c: Check) = Instant.ofEpochMilli(c.time).atZone(zone)
        fun value(list: List<Check>) = 100 * list.map { it.features.tremorFraction }.average()
        fun share(list: List<Check>) = if (list.size < 8) "n/a" else value(list).f(0) + "%"
        fun strength(list: List<Check>) = Stats.median(list.filter { it.features.tremorDetected }.map { it.features.tremorRmsWhenPresent }).f(1)

        val settings = usable.map { it.setting }.distinct()
        val parts: List<Pair<String, (Check) -> Boolean>> = listOf(
            "Whole day" to { _ -> true },
            "Morning (8–12)" to { c -> at(c).hour in 8..11 },
            "Afternoon (12–17)" to { c -> at(c).hour in 12..16 },
            "Early evening (17–20)" to { c -> at(c).hour in 17..19 },
            "Late evening (20–24)" to { c -> at(c).hour in 20..23 },
            "Daytime (10–18)" to { c -> at(c).hour in 10..17 },
            "Daytime, arm still" to { c -> at(c).hour in 10..17 && c.features.context == MovementContext.REST },
            "Daytime, arm in use" to { c -> at(c).hour in 10..17 && c.features.context == MovementContext.ACTIVE },
        )
        text.appendLine("# Finished settings side by side").appendLine()
        if (rule != null) text.appendLine("Analysed with a candidate rule, not the rules in the app: $rule.").appendLine()
        text.appendLine("Hidden checks while awake. Per cell: time with tremor · checks · median strength when present (deg/s).").appendLine()
        text.append(
            table(
                listOf("Part of the day") + settings,
                parts.map { (name, keep) ->
                    listOf(name) + settings.map { s ->
                        val list = usable.filter { it.setting == s && keep(it) }
                        "${share(list)} · ${list.size} · ${strength(list)}"
                    }
                },
            ),
        )
        text.appendLine()

        text.appendLine("## Per day").appendLine()
        settings.forEach { s ->
            text.appendLine("**$s**").appendLine()
            val days = usable.filter { it.setting == s }.groupBy { at(it).toLocalDate() }.toSortedMap()
            text.append(
                table(
                    listOf("Day", "Weekday") + parts.take(6).map { it.first },
                    days.map { (date, list) -> listOf(date.toString(), date.dayOfWeek.toString().take(3)) + parts.take(6).map { (_, keep) -> share(list.filter(keep)) + " (${list.count(keep)})" } },
                ),
            )
            text.appendLine()
        }

        if (settings.size >= 2) {
            text.appendLine("## Is the difference more than the days differ among themselves?").appendLine()
            text.appendLine("Per part of the day, each day with at least 20 checks counts once.").appendLine()
            val a = settings[0]
            settings.drop(1).forEach { b ->
                val rows = ArrayList<List<String>>()
                parts.take(6).forEach { (name, keep) ->
                    fun dayValues(s: String) = usable.filter { it.setting == s && keep(it) }.groupBy { at(it).toLocalDate() }.values.filter { it.size >= 20 }.map { value(it) }
                    val va = dayValues(a)
                    val vb = dayValues(b)
                    if (va.size >= 2 && vb.size >= 2) {
                        val se = sqrt(Stats.sd(va).let { it * it } / va.size + Stats.sd(vb).let { it * it } / vb.size)
                        val diff = vb.average() - va.average()
                        rows += listOf(
                            name, "${va.average().f(0)}% (${va.size} days)", "${vb.average().f(0)}% (${vb.size} days)",
                            (if (diff >= 0) "+" else "") + diff.f(0) + " points", "±" + (2 * se).f(0) + " points",
                            if (kotlin.math.abs(diff) > 2 * se) "yes" else "no",
                        )
                    } else {
                        rows += listOf(name, "${va.size} days", "${vb.size} days", "n/a", "n/a", "too few days")
                    }
                }
                text.append(table(listOf("Part of the day", a, b, "Difference", "Uncertainty (about 95%)", "Stands out?"), rows))
                text.appendLine()
            }
        }
        if (settings.size >= 2) {
            text.appendLine("## As the app will show it").appendLine()
            fun samples(s: String) = usable.filter { it.setting == s }.map { Sample(it.time, it.features) }
            settings.drop(1).forEach { b ->
                val rows = app.tremolo.shared.stats.DayParts.compare(samples(settings[0]), samples(b), zone)
                text.append(
                    table(
                        listOf("Part of the day", "A: ${settings[0]}", "B: $b", "Verdict"),
                        rows.map { listOf(it.part.title, it.a?.tremorTimePct?.let { v -> v.f(0) + "%" } ?: "n/a", it.b?.tremorTimePct?.let { v -> v.f(0) + "%" } ?: "n/a", it.verdict.toString()) },
                    ),
                )
                val whole = TrialStatistics.compare(samples(settings[0]), samples(b), zone = zone).tremorTime
                text.appendLine().appendLine("Whole day: ${whole.verdict}" + (whole.difference?.let { d -> ", difference ${d.value.f(1)} (${d.low.f(1)} to ${d.high.f(1)})" } ?: "")).appendLine()
            }
        }
        return text.toString()
    }
}
