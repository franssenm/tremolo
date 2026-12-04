package app.tremolo.bench

import app.tremolo.shared.dsp.TremorAnalyzer
import app.tremolo.shared.dsp.WindowFeatures
import app.tremolo.shared.stats.Sample
import app.tremolo.shared.stats.SleepClassifier
import app.tremolo.shared.stats.TrialStatistics
import java.time.Instant
import java.time.ZoneId

/** Does the time of day explain part of the variation in time with tremor? */
class Hours(private val data: Dataset) {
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
        fun at(c: Check) = Instant.ofEpochMilli(c.time).atZone(zone)
        fun share(list: List<Check>) = if (list.size < 8) "n/a" else (100 * list.map { it.features.tremorFraction }.average()).f(0) + "%"
        fun strength(list: List<Check>) = Stats.median(list.filter { it.features.tremorDetected }.map { it.features.tremorRmsWhenPresent }).f(1)

        text.appendLine("# Time of day and time with tremor").appendLine()
        text.appendLine("Setting \"$label\", finished trials only, ${usable.size} usable checks while awake.").appendLine()

        text.appendLine("## Per two hours, all days together").appendLine()
        val byHour = usable.groupBy { at(it).hour / 2 * 2 }.toSortedMap()
        text.append(
            table(
                listOf("From", "Checks", "Time with tremor", "Checks with tremor", "Median strength when present (deg/s)", "Arm in use"),
                byHour.map { (hour, list) ->
                    listOf(
                        "%02d:00".format(hour), list.size.toString(), share(list), pct(list.count { it.features.tremorDetected }, list.size),
                        strength(list), pct(list.count { it.features.context.name == "ACTIVE" }, list.size),
                    )
                },
            ),
        )
        text.appendLine()

        text.appendLine("## Per day and part of the day").appendLine()
        val parts = listOf("Morning (until 12)" to 0..11, "Afternoon (12–17)" to 12..16, "Early evening (17–20)" to 17..19, "Late evening (from 20)" to 20..23)
        val days = usable.groupBy { at(it).toLocalDate() }.toSortedMap()
        text.append(
            table(
                listOf("Day", "Weekday") + parts.map { it.first } + listOf("Whole day"),
                days.map { (date, list) ->
                    listOf(date.toString(), date.dayOfWeek.toString().take(3)) + parts.map { (_, hours) -> share(list.filter { at(it).hour in hours }) } + listOf(share(list))
                },
            ),
        )
        text.appendLine()
        text.append(
            table(
                listOf("Part of the day", "Checks", "Time with tremor", "Day-to-day spread (SD, points)"),
                parts.map { (name, hours) ->
                    val list = usable.filter { at(it).hour in hours }
                    val perDay = days.values.map { d -> d.filter { at(it).hour in hours } }.filter { it.size >= 8 }.map { d -> 100 * d.map { it.features.tremorFraction }.average() }
                    listOf(name, list.size.toString(), share(list), Stats.sd(perDay).f(1))
                },
            ),
        )
        return text.toString()
    }
}
