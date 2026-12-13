package app.tremolo.bench

import app.tremolo.shared.dsp.AnalyzerParams
import app.tremolo.shared.dsp.MovementContext
import app.tremolo.shared.dsp.TremorAnalyzer
import app.tremolo.shared.dsp.WindowFeatures
import app.tremolo.shared.model.SensorSeries
import app.tremolo.shared.stats.Sample
import app.tremolo.shared.stats.SleepClassifier
import app.tremolo.shared.stats.TrialStatistics
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Random
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Replays the recordings copied from the phone through the tremor analysis and writes a
 * report on how far its results can be trusted.
 *
 * Run from the project root: ./gradlew :bench:run --args="<data folder>"
 * The folder holds raw/ and the files written by tools/export_windows.py.
 */
fun main(args: Array<String>) {
    // "pads <folder of the PADS dataset> <folder for the report>" runs the open dataset instead.
    if (args.firstOrNull() == "pads") {
        val out = File(args[2], "pads-v${TremorAnalyzer.VERSION}.md")
        out.writeText(Pads(File(args[1])).run())
        println("Report written to ${out.absolutePath}")
        return
    }
    // "compare <data folder> <folder of the PADS dataset>" sets candidate rules against the current ones.
    if (args.firstOrNull() == "compare") {
        val out = File(args[1], "compare-slow-rule.md")
        out.writeText(Compare(Dataset(File(args[1])), Pads(File(args[2]))).run())
        println("Report written to ${out.absolutePath}")
        return
    }
    if (args.firstOrNull() == "trace") {
        val out = File(args[1], "trace-arm-use.md")
        out.writeText(Trace(Dataset(File(args[1]))).run())
        println("Report written to ${out.absolutePath}")
        return
    }
    if (args.firstOrNull() == "steady") {
        val out = File(args[1], "steady-arm-still.md")
        out.writeText(Steady(Dataset(File(args[1]))).run())
        println("Report written to ${out.absolutePath}")
        return
    }
    if (args.firstOrNull() == "hours") {
        val out = File(args[1], "time-of-day.md")
        out.writeText(Hours(Dataset(File(args[1]))).run())
        println("Report written to ${out.absolutePath}")
        return
    }
    if (args.firstOrNull() == "agree") {
        val out = File(args[1], "agree-still-in-use.md")
        out.writeText(Agree(Dataset(File(args[1]))).run())
        println("Report written to ${out.absolutePath}")
        return
    }
    if (args.firstOrNull() == "explore") {
        val out = File(args[1], "explore-guided.md")
        out.writeText(Explore(Dataset(File(args[1])), File(args[1])).run())
        println("Report written to ${out.absolutePath}")
        return
    }
    if (args.firstOrNull() == "labels") {
        val out = File(args[1], "guided-sessions.md")
        out.writeText(Labels(Dataset(File(args[1])), File(args[1])).run())
        println("Report written to ${out.absolutePath}")
        return
    }
    if (args.firstOrNull() == "posture") {
        val out = File(args[1], "arm-position.md")
        out.writeText(Posture(Dataset(File(args[1]))).run())
        println("Report written to ${out.absolutePath}")
        return
    }
    if (args.firstOrNull() == "settings") {
        // "settings <data folder> <ratio>" repeats the comparison with the candidate slow-movement rule.
        val ratio = args.getOrNull(2)?.toDouble()
        val out = File(args[1], if (ratio == null) "settings-side-by-side.md" else "settings-side-by-side-candidate-$ratio.md")
        val settings = if (ratio == null) Settings(Dataset(File(args[1])))
        else Settings(Dataset(File(args[1])), app.tremolo.shared.dsp.AnalyzerParams(minTremorToSlowRatio = ratio), "shaking at least $ratio× slow movement")
        out.writeText(settings.run())
        println("Report written to ${out.absolutePath}")
        return
    }
    val dir = File(args.firstOrNull() ?: error("Give the data folder as the argument."))
    val data = Dataset(dir)
    val out = File(dir, "audit-v${TremorAnalyzer.VERSION}.md")
    out.writeText(Audit(data).run())
    println("Report written to ${out.absolutePath}")
}

private class Quality(val hz: Double, val jitterMs: Double, val maxGapMs: Double, val seconds: Double)

private class Analysed(
    val rec: Recording,
    val features: WindowFeatures?,
    val gyro: Quality,
    val accel: Quality,
) {
    val sample: Sample? get() = features?.let { Sample(rec.startMillis, it) }
}

private class Audit(private val data: Dataset) {
    private val zone = ZoneId.systemDefault()
    private val base = AnalyzerParams()
    private val text = StringBuilder()

    private fun h(title: String) {
        text.appendLine().appendLine("## $title").appendLine()
    }

    private fun p(line: String) {
        text.appendLine(line).appendLine()
    }

    fun run(): String {
        val withRaw = data.recordings.filter { it.hasRaw }
        val analysed = withRaw.mapNotNull { rec ->
            val raw = rec.raw() ?: return@mapNotNull null
            Analysed(rec, TremorAnalyzer.analyze(raw, base), quality(raw.gyro), quality(raw.accel))
        }
        val passive = analysed.filter { it.rec.kind == "PASSIVE" && it.features != null }
        val split = SleepClassifier.split(passive.map { it.sample!! })
        val asleepTimes = split.asleep.map { it.timeMillis }.toSet()
        val awake = passive.filter { it.rec.startMillis !in asleepTimes }
        val asleep = passive.filter { it.rec.startMillis in asleepTimes }

        text.appendLine("# Audit of the tremor analysis, version ${TremorAnalyzer.VERSION}")
        p("Made from the recordings copied from the phone. Recordings of a trial that is still running are included in the totals only, never shown per setting.")

        overview(analysed, passive, awake, asleep)
        sanity(analysed)
        signalQuality(analysed, passive)
        found(awake)
        sleep(asleep, passive)
        rules(awake)
        thresholds(awake)
        recovery(asleep, awake)
        repeatability(awake)
        ratings(awake)
        labelled(analysed)
        return text.toString()
    }

    private fun quality(series: SensorSeries): Quality {
        if (series.size < 3) return Quality(0.0, 0.0, 0.0, 0.0)
        val gaps = (1 until series.size).map { (series.timestampsNanos[it] - series.timestampsNanos[it - 1]) / 1e6 }
        return Quality(
            hz = 1000.0 / Stats.median(gaps),
            jitterMs = Stats.percentile(gaps, 0.99) - Stats.percentile(gaps, 0.01),
            maxGapMs = gaps.max(),
            seconds = (series.timestampsNanos[series.size - 1] - series.timestampsNanos[0]) / 1e9,
        )
    }

    private fun overview(analysed: List<Analysed>, passive: List<Analysed>, awake: List<Analysed>, asleep: List<Analysed>) {
        h("1. What was analysed")
        val first = analysed.minOf { it.rec.startMillis }
        val last = analysed.maxOf { it.rec.startMillis }
        p("${data.recordings.size} recordings in the database, ${analysed.size} with a readable raw file, from ${date(first)} to ${date(last)}.")
        text.append(
            table(
                listOf("Kind", "Recordings"),
                analysed.groupingBy { it.rec.kind }.eachCount().map { listOf(it.key, it.value.toString()) } +
                    listOf(
                        listOf("Hidden checks, awake", awake.size.toString()),
                        listOf("Hidden checks, judged asleep", asleep.size.toString()),
                        listOf("With a label", analysed.count { it.rec.label != null }.toString()),
                    ),
            ),
        )
        p("")
        check(passive.isNotEmpty())
    }

    /** The bench must give what the phone gave, or nothing below says anything about the app. */
    private fun sanity(analysed: List<Analysed>) {
        h("2. Does the bench reproduce the phone?")
        val comparable = analysed.filter { it.rec.stored != null && it.features != null }
        val different = comparable.count {
            val a = it.rec.stored!!
            val b = it.features!!
            a.segmentClasses != b.segmentClasses || abs(a.tremorFraction - b.tremorFraction) > 1e-9 ||
                abs(a.tremorRmsDegPerSec - b.tremorRmsDegPerSec) > 1e-6
        }
        p("${comparable.size} recordings compared with the analysis stored on the phone: **${comparable.size - different} identical, $different different**.")
    }

    private fun signalQuality(analysed: List<Analysed>, passive: List<Analysed>) {
        h("3. Signal quality")
        fun row(name: String, values: List<Double>, decimals: Int = 1) = listOf(
            name, Stats.percentile(values, 0.05).f(decimals), Stats.median(values).f(decimals), Stats.percentile(values, 0.95).f(decimals),
            values.min().f(decimals), values.max().f(decimals),
        )
        text.append(
            table(
                listOf("Measure", "5%", "median", "95%", "lowest", "highest"),
                listOf(
                    row("Gyroscope readings per second", analysed.map { it.gyro.hz }),
                    row("Accelerometer readings per second", analysed.map { it.accel.hz }),
                    row("Gyroscope timing spread (ms, 1%–99%)", analysed.map { it.gyro.jitterMs }, 2),
                    row("Longest gap between gyroscope readings (ms)", analysed.map { it.gyro.maxGapMs }),
                    row("Length of recording (s)", analysed.map { it.gyro.seconds }),
                ),
            ),
        )
        p("")
        val slow = analysed.count { it.gyro.hz < 45 }
        val gappy = analysed.count { it.gyro.maxGapMs > 100 }
        p("Recordings under 45 readings per second: $slow. Recordings with a gap over 0.1 s: $gappy.")

        // The stillest recordings show what the sensor itself adds.
        val stillest = passive.sortedBy { it.features!!.tremorRmsDegPerSec + it.features.lowFreqRmsDegPerSec }.take(30)
        val fs = if (Stats.median(analysed.map { it.gyro.hz }) >= 95) 100.0 else 50.0
        val bands = listOf(0.5 to 3.0, 3.0 to 8.0, 8.0 to 12.0, 12.0 to 20.0, 20.0 to fs / 2 - 1)
        val levels = bands.map { ArrayList<Double>() }
        val bandRms = ArrayList<Double>()
        stillest.forEach { item ->
            val psd = item.rec.raw()?.let { TremorAnalyzer.spectrum(it, base.copy(sampleRateHz = fs)) } ?: return@forEach
            bands.forEachIndexed { i, (lo, hi) -> levels[i] += psd.bandPower(lo, hi) / (hi - lo) }
            bandRms += sqrt(psd.bandPower(base.tremorLoHz, base.tremorHiHz))
        }
        p("Sensor noise, from the ${stillest.size} stillest hidden checks: **${Stats.median(bandRms).f(2)} deg/s** RMS in the 3–12 Hz band (median). The tremor threshold is ${base.minTremorRmsDegPerSec.f(1)} deg/s.")
        text.append(
            table(
                listOf("Band (Hz)", "Median noise level ((deg/s)² per Hz)"),
                bands.mapIndexed { i, (lo, hi) -> listOf("${lo.f(1)}–${hi.f(1)}", Stats.median(levels[i]).f(5)) },
            ),
        )
        p("")
        p("A level that drops towards the higher bands means the watch filters its own readings there.")
    }

    private fun found(awake: List<Analysed>) {
        h("4. What the analysis reports while awake")
        val rows = MovementContext.entries.map { context ->
            val group = awake.filter { it.features!!.context == context }
            val detected = group.filter { it.features!!.tremorDetected }
            val spill = Stats.spearman(
                detected.map { it.features!!.lowFreqRmsDegPerSec }, detected.map { it.features!!.tremorRmsWhenPresent },
            )
            listOf(
                context.name, group.size.toString(), pct(detected.size, group.size),
                (group.map { it.features!!.tremorFraction }.ifEmpty { listOf(Double.NaN) }.average() * 100).f(1) + "%",
                Stats.median(detected.map { it.features!!.dominantFreqHz }).f(1),
                Stats.median(detected.map { it.features!!.tremorRmsWhenPresent }).f(1),
                spill.f(2),
            )
        }
        text.append(
            table(
                listOf("Arm", "Checks", "With tremor", "Time with tremor", "Median Hz", "Median strength (deg/s)", "Strength follows slow movement (rank corr.)"),
                rows,
            ),
        )
        p("")
        p("The last column: when the reported tremor strength rises and falls with the amount of ordinary slow movement, part of that strength is the movement itself, not tremor.")
        val detected = awake.filter { it.features!!.tremorDetected }
        val histogram = detected.groupingBy { it.features!!.dominantFreqHz.toInt() }.eachCount().toSortedMap()
        text.append(table(listOf("Frequency (Hz)", "Checks with tremor"), histogram.map { listOf("${it.key}–${it.key + 1}", it.value.toString()) }))
        p("")
    }

    private fun sleep(asleep: List<Analysed>, passive: List<Analysed>) {
        h("5. False alarms where no tremor is expected")
        val detected = asleep.count { it.features!!.tremorDetected }
        p("Tremor stops in sleep. Of ${asleep.size} checks judged asleep, **$detected (${pct(detected, asleep.size)}) were reported as tremor**; time with tremor ${(asleep.map { it.features!!.tremorFraction }.ifEmpty { listOf(Double.NaN) }.average() * 100).f(2)}%.")
        val motionless = passive.filter { SleepClassifier.isMotionless(it.features!!) }
        p("Checks with the arm completely motionless: ${motionless.size}, reported as tremor: ${motionless.count { it.features!!.tremorDetected }}.")
        p("These say little about false alarms during activity, which need labelled recordings.")
    }

    private fun rules(awake: List<Analysed>) {
        h("6. Which rule decides")
        val codes = "QTSHBIWO"
        val names = mapOf(
            'Q' to "quiet", 'T' to "tremor", 'S' to "tail of slow movement", 'H' to "harmonic of slow rhythm",
            'B' to "broadband", 'I' to "impact (spiky)", 'W' to "walking", 'O' to "outside personal range",
        )
        val contexts = listOf(MovementContext.REST, MovementContext.ACTIVE, MovementContext.GROSS)
        val counts = contexts.associateWith { context ->
            awake.filter { it.features!!.context == context }.flatMap { it.features!!.segmentClasses.toList() }.groupingBy { it }.eachCount()
        }
        text.append(
            table(
                listOf("Segment judged as") + contexts.map { "${it.name} (share of seconds)" },
                codes.map { code ->
                    listOf(names.getValue(code)) + contexts.map { pct(counts.getValue(it)[code] ?: 0, counts.getValue(it).values.sum()) }
                },
            ),
        )
        p("")
        // Spiky or smeared seconds right next to tremor seconds are likely tremor that was untidy.
        var untidy = 0
        var untidyNextToTremor = 0
        awake.forEach { item ->
            val s = item.features!!.segmentClasses
            s.forEachIndexed { i, c ->
                if (c == 'I' || c == 'B') {
                    untidy++
                    if (s.getOrNull(i - 1) == 'T' || s.getOrNull(i + 1) == 'T') untidyNextToTremor++
                }
            }
        }
        p("Seconds rejected as spiky or broadband: $untidy, of which **$untidyNextToTremor (${pct(untidyNextToTremor, untidy)}) lie directly next to a second judged tremor**. Those are candidates for irregular or jerky tremor that is now thrown away.")
        val tremorSeconds = awake.sumOf { item -> item.features!!.segmentClasses.count { it == 'T' } }
        val counted = awake.sumOf { it.features!!.tremorFraction * it.features.durationSeconds }
        p("Seconds judged tremor: $tremorSeconds. Seconds that end up counted as tremor after the strength and 3-second rules: ${counted.f(0)}.")
    }

    private fun usable(features: WindowFeatures, time: Long) = TrialStatistics.isUsable(Sample(time, features))

    private fun thresholds(awake: List<Analysed>) {
        h("7. How much the result hangs on each threshold")
        val variants: List<Pair<String, (Double) -> AnalyzerParams>> = listOf(
            "Minimum strength (${base.minTremorRmsDegPerSec} deg/s)" to { k -> base.copy(minTremorRmsDegPerSec = base.minTremorRmsDegPerSec * k) },
            "Minimum peak concentration (${base.minConcentration})" to { k -> base.copy(minConcentration = base.minConcentration * k) },
            "Maximum spikiness (${base.maxCrestFactor})" to { k -> base.copy(maxCrestFactor = base.maxCrestFactor * k) },
            "Minimum duration (${base.minBurstSeconds} s)" to { k -> base.copy(minBurstSeconds = base.minBurstSeconds * k) },
            "Harmonic rule dominance (${base.harmonicLowDominance})" to { k -> base.copy(harmonicLowDominance = base.harmonicLowDominance * k) },
            "Width counted as the peak (±${base.peakHalfWidthHz} Hz)" to { k -> base.copy(peakHalfWidthHz = base.peakHalfWidthHz * k) },
        )
        // Every fourth check is enough to see the effect and keeps this quick.
        val subset = awake.filterIndexed { i, _ -> i % 4 == 0 }
        val sums = Array(variants.size) { DoubleArray(2) }
        val counts = Array(variants.size) { IntArray(2) }
        var baseSum = 0.0
        var baseCount = 0
        subset.forEach { item ->
            val raw = item.rec.raw() ?: return@forEach
            if (usable(item.features!!, item.rec.startMillis)) {
                baseSum += item.features.tremorFraction
                baseCount++
            }
            variants.forEachIndexed { v, (_, make) ->
                listOf(0.8, 1.2).forEachIndexed { side, k ->
                    val features = TremorAnalyzer.analyze(raw, make(k)) ?: return@forEachIndexed
                    if (usable(features, item.rec.startMillis)) {
                        sums[v][side] += features.tremorFraction
                        counts[v][side]++
                    }
                }
            }
        }
        val baseline = 100.0 * baseSum / baseCount
        p("Time with tremor over ${subset.size} awake checks (every fourth), walking and large movement left out as in the app: **${baseline.f(1)}%**.")
        text.append(
            table(
                listOf("Threshold (current value)", "20% lower", "20% higher"),
                variants.mapIndexed { v, (name, _) ->
                    listOf(name) + (0..1).map { side -> (100.0 * sums[v][side] / counts[v][side]).f(1) + "%" }
                },
            ),
        )
        p("")
        p("A threshold whose 20% shift moves the result by several points is one the conclusions lean on.")
    }

    private fun recovery(asleep: List<Analysed>, awake: List<Analysed>) {
        h("8. Is a known tremor found?")
        p("An artificial tremor was mixed into real recordings in which the analysis found none. This tests the arithmetic of the analysis, not whether real tremor looks like the artificial one.")
        val random = Random(1)
        fun pick(list: List<Analysed>) = list.filter { !it.features!!.tremorDetected }.shuffled(random).take(80)
        val sets = listOf(
            "asleep" to pick(asleep),
            "awake, arm still" to pick(awake.filter { it.features!!.context == MovementContext.REST }),
            "awake, arm in use" to pick(awake.filter { it.features!!.context == MovementContext.ACTIVE }),
        )
        val amplitudes = listOf(1.0, 2.0, 4.0, 8.0, 16.0, 32.0)
        val freqs = listOf(4.0, 5.0, 6.5)
        sets.forEach { (name, backgrounds) ->
            class Cell {
                var n = 0
                var found = 0
                val timeRatio = ArrayList<Double>()
                val freqError = ArrayList<Double>()
                val ampRatio = ArrayList<Double>()
            }
            val cells = TremorShape.entries.associateWith { amplitudes.associateWith { Cell() } }
            backgrounds.forEachIndexed { index, item ->
                val raw = item.rec.raw() ?: return@forEachIndexed
                val freq = freqs[index % freqs.size]
                TremorShape.entries.forEach { shape ->
                    amplitudes.forEach { amplitude ->
                        val injected = Injection.inject(raw, shape, freq, amplitude, random)
                        val features = TremorAnalyzer.analyze(injected.window, base) ?: return@forEach
                        val cell = cells.getValue(shape).getValue(amplitude)
                        cell.n++
                        cell.timeRatio += features.tremorFraction / injected.onFraction
                        if (features.tremorDetected) {
                            cell.found++
                            cell.freqError += abs(features.dominantFreqHz - freq)
                            cell.ampRatio += features.tremorRmsWhenPresent / amplitude
                        }
                    }
                }
            }
            p("**Background: $name** (${backgrounds.size} recordings). Share of recordings in which the tremor was found, by its strength:")
            text.append(
                table(
                    listOf("Tremor") + amplitudes.map { "${it.f(0)} deg/s" },
                    TremorShape.entries.map { shape ->
                        listOf(shape.title) + amplitudes.map { a -> cells.getValue(shape).getValue(a).let { pct(it.found, it.n) } }
                    },
                ),
            )
            p("")
            p("Share of the tremor's time that was counted (100% is right), and how the reported strength and frequency compare, at 8 deg/s:")
            text.append(
                table(
                    listOf("Tremor", "Time counted", "Reported ÷ true strength", "Frequency error (Hz, median)"),
                    TremorShape.entries.map { shape ->
                        val cell = cells.getValue(shape).getValue(8.0)
                        listOf(shape.title, (100 * cell.timeRatio.average()).f(0) + "%", Stats.median(cell.ampRatio).f(2), Stats.median(cell.freqError).f(2))
                    },
                ),
            )
            p("")
        }
    }

    private fun day(millis: Long): LocalDate = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()

    private fun date(millis: Long) = day(millis).toString()

    private fun repeatability(awake: List<Analysed>) {
        h("9. Repeatability from day to day on one setting")
        // The setting with the most finished trials; a running trial is never shown.
        val now = System.currentTimeMillis()
        val finished = data.trials.filter { it.endMillis < now }
        val label = finished.groupingBy { it.label }.eachCount().maxByOrNull { it.value }?.key ?: return p("No finished trials.")
        val ids = finished.filter { it.label == label }.map { it.id }.toSet()
        val usable = awake.filter { it.rec.trialId in ids && usable(it.features!!, it.rec.startMillis) }
        val days = usable.groupBy { day(it.rec.startMillis) }.filter { it.value.size >= 50 }.toSortedMap()
        if (days.size < 3) return p("Too few full days on \"$label\".")
        val tremorTime = days.values.map { list -> 100 * list.map { it.features!!.tremorFraction }.average() }
        val strength = days.values.map { list -> Stats.median(list.map { it.features!!.tremorRmsDegPerSec }) }
        text.append(
            table(
                listOf("Day", "Usable checks", "Time with tremor", "Median strength (deg/s)"),
                days.entries.mapIndexed { i, (date, list) -> listOf(date.toString(), list.size.toString(), tremorTime[i].f(1) + "%", strength[i].f(1)) },
            ),
        )
        p("")
        val sdTime = Stats.sd(tremorTime)
        val sdStrength = Stats.sd(strength)
        p("Setting \"$label\", ${days.size} days. Time with tremor: mean ${tremorTime.average().f(1)}%, day-to-day spread (SD) ${sdTime.f(1)} points. Median strength: mean ${strength.average().f(1)} deg/s, SD ${sdStrength.f(1)}.")
        fun mdc(sd: Double, daysPerSide: Int) = 1.96 * sqrt(2.0) * sd / sqrt(daysPerSide.toDouble())
        text.append(
            table(
                listOf("Days measured per setting", "Smallest difference in time with tremor that stands out (95%)", "Same for median strength (deg/s)"),
                listOf(1, 3, 7).map { n -> listOf(n.toString(), mdc(sdTime, n).f(1) + " points", mdc(sdStrength, n).f(1)) },
            ),
        )
        p("")
        p("These assume days differ from each other at random and equally on every setting; with ${days.size} days the spread itself is only roughly known.")

        // Does one half of a day's checks agree with the other half?
        val random = Random(2)
        val correlations = (1..200).map {
            val halves = days.values.map { list ->
                val shuffled = list.shuffled(random)
                val a = shuffled.take(shuffled.size / 2).map { it.features!!.tremorFraction }.average()
                val b = shuffled.drop(shuffled.size / 2).map { it.features!!.tremorFraction }.average()
                a to b
            }
            Stats.pearson(halves.map { it.first }, halves.map { it.second })
        }.filter { !it.isNaN() }
        val r = correlations.average()
        p("Split-half agreement of a day's time with tremor: r = ${r.f(2)}; for the whole day (Spearman-Brown) ${(2 * r / (1 + r)).f(2)}. Over ${days.size} days this is a rough figure.")
    }

    private fun ratings(awake: List<Analysed>) {
        h("10. Agreement with the daily ratings")
        // Only days that lie wholly in the past of every running trial.
        val now = System.currentTimeMillis()
        val runningFrom = data.trials.filter { it.endMillis >= now }.minOfOrNull { it.startMillis } ?: Long.MAX_VALUE
        val byDay = awake.filter { it.rec.startMillis < runningFrom && usable(it.features!!, it.rec.startMillis) }
            .groupBy { day(it.rec.startMillis).toEpochDay() }.filter { it.value.size >= 50 }
        val pairs = data.ratings.mapNotNull { rating -> byDay[rating.epochDay]?.let { rating.tremor.toDouble() to 100 * it.map { w -> w.features!!.tremorFraction }.average() } }
        if (pairs.size < 4) return p("Too few rated days with enough checks (${pairs.size}).")
        p("${pairs.size} rated days. Rank correlation between the wearer's tremor score and measured time with tremor: ${Stats.spearman(pairs.map { it.first }, pairs.map { it.second }).f(2)}. The scores given were ${pairs.map { it.first.toInt() }.sorted().joinToString(", ")}; with so little variation this says almost nothing either way.")
    }

    private fun labelled(analysed: List<Analysed>) {
        h("11. Labelled recordings")
        val rows = analysed.filter { it.rec.label != null && it.features != null }.sortedBy { it.rec.label }.map {
            val f = it.features!!
            listOf(
                it.rec.label!!, it.rec.rating?.toString() ?: "", if (f.tremorDetected) "yes" else "no",
                (100 * f.tremorFraction).f(0) + "%", f.dominantFreqHz.f(1), f.tremorRmsWhenPresent.f(1), f.context.name, "`${f.segmentClasses}`",
            )
        }
        if (rows.isEmpty()) return p("None.")
        text.append(table(listOf("Label", "Score", "Tremor found", "Time", "Hz", "Strength", "Arm", "Per second"), rows))
        p("")
        p("${rows.size} labelled recordings is far too few to state an accuracy.")
    }
}
