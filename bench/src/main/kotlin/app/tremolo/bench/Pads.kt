package app.tremolo.bench

import app.tremolo.shared.dsp.AnalyzerParams
import app.tremolo.shared.dsp.TremorAnalyzer
import app.tremolo.shared.dsp.WindowFeatures
import app.tremolo.shared.model.RawWindow
import app.tremolo.shared.model.SensorSeries
import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Runs the tremor analysis over PADS, an open set of smartwatch recordings of people with
 * Parkinson's disease, other movement disorders and healthy controls doing scripted tasks
 * (Varghese et al. 2024, PhysioNet, doi 10.13026/m0w9-zx22, CC BY-NC-SA 4.0).
 *
 * PADS says who has which diagnosis, not whether a given recording shows tremor. So it can
 * show how often the analysis reports tremor in healthy people, and whether it reports more
 * in the groups that have more, but not an accuracy per recording.
 */
class Pads(private val dir: File) {
    private val g = 9.80665
    private val sampleRateHz = 100.0

    /** The watch buzzed at the start of each recording; the dataset advises cutting this off. */
    private val skipSeconds = 0.5

    val categories = mapOf(
        "Relaxed" to "rest", "RelaxedTask" to "rest",
        "LiftHold" to "posture", "StretchHold" to "posture", "HoldWeight" to "posture",
        "PointFinger" to "movement", "DrinkGlas" to "movement", "CrossArms" to "movement",
        "TouchIndex" to "movement", "TouchNose" to "movement",
        "Entrainment" to "entrainment",
    )

    /** Hands every readable recording to [block]: person, diagnosis, task, wrist and the readings. */
    fun each(block: (String, String, String, String, RawWindow) -> Unit) {
        val json = Json { ignoreUnknownKeys = true }
        val conditions = File(dir, "patients").listFiles { f -> f.name.endsWith(".json") }.orEmpty().associate { file ->
            val o = json.parseToJsonElement(file.readText()).jsonObject
            o["id"]!!.jsonPrimitive.content to o["condition"]!!.jsonPrimitive.content
        }
        File(dir, "movement/timeseries").listFiles { f -> f.name.endsWith(".txt") }.orEmpty().sortedBy { it.name }.forEach { file ->
            val parts = file.nameWithoutExtension.split('_')
            if (parts.size != 3) return@forEach
            val window = runCatching { read(file) }.getOrNull() ?: return@forEach
            block(parts[0], conditions[parts[0]] ?: "unknown", parts[1], parts[2], window)
        }
    }

    private class Result(val subject: String, val condition: String, val task: String, val wrist: String, val features: WindowFeatures)

    fun run(params: AnalyzerParams = AnalyzerParams()): String {
        val json = Json { ignoreUnknownKeys = true }
        val conditions = File(dir, "patients").listFiles { f -> f.name.endsWith(".json") }.orEmpty().associate { file ->
            val o = json.parseToJsonElement(file.readText()).jsonObject
            o["id"]!!.jsonPrimitive.content to o["condition"]!!.jsonPrimitive.content
        }
        val files = File(dir, "movement/timeseries").listFiles { f -> f.name.endsWith(".txt") }.orEmpty().sortedBy { it.name }
        var unreadable = 0
        val results = files.mapNotNull { file ->
            val parts = file.nameWithoutExtension.split('_')
            if (parts.size != 3) return@mapNotNull null
            val window = runCatching { read(file) }.getOrNull()
            val features = window?.let { TremorAnalyzer.analyze(it, params) }
            if (features == null) {
                unreadable++
                return@mapNotNull null
            }
            Result(parts[0], conditions[parts[0]] ?: "unknown", parts[1], parts[2], features)
        }

        val text = StringBuilder()
        fun p(line: String) {
            text.appendLine(line).appendLine()
        }
        text.appendLine("# The tremor analysis (version ${TremorAnalyzer.VERSION}) on the PADS open dataset").appendLine()
        p("${results.size} recordings of ${results.map { it.subject }.distinct().size} people analysed ($unreadable could not be read or were too short). Each is one task on one wrist, about 10 or 20 seconds, Apple Watch at 100 readings a second.")
        p("PADS gives each person's diagnosis, not whether a recording shows tremor. Many people with Parkinson's have little or no tremor, and healthy people can shake a little when holding a weight. Read the figures with that in mind.")

        val groups = results.groupBy { it.condition }.entries.sortedByDescending { it.value.size }.map { it.key }
        text.appendLine("## Who is in it").appendLine()
        text.append(
            table(
                listOf("Diagnosis", "People", "Recordings"),
                groups.map { group ->
                    val rows = results.filter { it.condition == group }
                    listOf(group, rows.map { it.subject }.distinct().size.toString(), rows.size.toString())
                },
            ),
        )
        p("")

        text.appendLine("## How often tremor is reported").appendLine()
        val kinds = listOf("rest", "posture", "movement", "entrainment")
        text.append(
            table(
                listOf("Diagnosis") + kinds.map { "Recordings with tremor: $it" } + kinds.map { "Time with tremor: $it" },
                groups.map { group ->
                    val rows = results.filter { it.condition == group }
                    listOf(group) +
                        kinds.map { kind -> rows.filter { categories[it.task] == kind }.let { r -> pct(r.count { it.features.tremorDetected }, r.size) } } +
                        kinds.map { kind ->
                            rows.filter { categories[it.task] == kind }.map { it.features.tremorFraction }
                                .let { if (it.isEmpty()) "n/a" else (100 * it.average()).f(1) + "%" }
                        }
                },
            ),
        )
        p("")

        val healthy = groups.firstOrNull { it.equals("Healthy", ignoreCase = true) }
        if (healthy != null) {
            text.appendLine("## Healthy people, task by task").appendLine()
            p("Tremor reported in a healthy person is most likely a false alarm, or the fine normal shaking everyone has.")
            val rows = results.filter { it.condition == healthy }
            text.append(
                table(
                    listOf("Task", "Kind", "Recordings", "With tremor", "Median Hz when found", "Median strength when found (deg/s)"),
                    rows.groupBy { it.task }.entries.sortedBy { kinds.indexOf(categories[it.key]) }.map { (task, list) ->
                        val found = list.filter { it.features.tremorDetected }
                        listOf(
                            task, categories[task] ?: "?", list.size.toString(), pct(found.size, list.size),
                            Stats.median(found.map { it.features.dominantFreqHz }).f(1),
                            Stats.median(found.map { it.features.tremorRmsWhenPresent }).f(1),
                        )
                    },
                ),
            )
            p("")

            text.appendLine("## Does it tell the groups apart?").appendLine()
            p("Per person: the average time with tremor over the rest and posture tasks, both wrists. The figure is the chance that a random person from the group scores higher than a random healthy person (0.5 = no better than a coin, 1.0 = always).")
            fun scores(group: String) = results.filter { it.condition == group && categories[it.task] in setOf("rest", "posture") }
                .groupBy { it.subject }.values.map { list -> list.map { it.features.tremorFraction }.average() }
            val healthyScores = scores(healthy)
            text.append(
                table(
                    listOf("Group against healthy", "People", "Chance of scoring higher", "Median time with tremor", "Healthy median"),
                    groups.filter { it != healthy }.map { group ->
                        val s = scores(group)
                        listOf(group, s.size.toString(), auc(s, healthyScores).f(2), (100 * Stats.median(s)).f(1) + "%", (100 * Stats.median(healthyScores)).f(1) + "%")
                    },
                ),
            )
            p("")
        }

        text.appendLine("## Frequencies found").appendLine()
        text.append(
            table(
                listOf("Diagnosis", "Recordings with tremor", "Median Hz", "25%–75% Hz", "Median strength (deg/s)"),
                groups.map { group ->
                    val found = results.filter { it.condition == group && it.features.tremorDetected }
                    val hz = found.map { it.features.dominantFreqHz }
                    listOf(
                        group, found.size.toString(), Stats.median(hz).f(1),
                        Stats.percentile(hz, 0.25).f(1) + "–" + Stats.percentile(hz, 0.75).f(1),
                        Stats.median(found.map { it.features.tremorRmsWhenPresent }).f(1),
                    )
                },
            ),
        )
        p("")
        return text.toString()
    }

    /** Chance that a value from [a] is above one from [b]; ties count half. */
    fun auc(a: List<Double>, b: List<Double>): Double {
        if (a.isEmpty() || b.isEmpty()) return Double.NaN
        var wins = 0.0
        for (x in a) for (y in b) wins += if (x > y) 1.0 else if (x == y) 0.5 else 0.0
        return wins / (a.size.toLong() * b.size)
    }

    /** Six channels: acceleration x, y, z in g, then rotation x, y, z in rad/s. */
    private fun read(file: File): RawWindow {
        var rows = file.readLines().filter { it.isNotBlank() }.map { line -> line.split(',').map { it.trim().toFloat() } }
        // One reading per line is expected; a file written the other way round is turned.
        if (rows.size <= 7 && rows[0].size > 7) rows = rows[0].indices.map { i -> rows.map { it[i] } }
        // Some files start with a time column.
        val offset = rows[0].size - 6
        require(offset in 0..1) { "Unexpected number of columns in ${file.name}: ${rows[0].size}" }
        val skip = (skipSeconds * sampleRateHz).toInt()
        val kept = rows.drop(skip)
        val n = kept.size
        val t = LongArray(n) { (it * 1e9 / sampleRateHz).toLong() }
        fun column(index: Int, scale: Double) = FloatArray(n) { (kept[it][offset + index] * scale).toFloat() }
        return RawWindow(
            SensorSeries(t, column(0, g), column(1, g), column(2, g)),
            SensorSeries(t.copyOf(), column(3, 1.0), column(4, 1.0), column(5, 1.0)),
        )
    }
}
