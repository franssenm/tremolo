package app.tremolo.bench

import app.tremolo.shared.dsp.AnalyzerParams
import app.tremolo.shared.dsp.TremorAnalyzer
import app.tremolo.shared.dsp.WindowFeatures
import java.io.File
import java.time.Instant
import java.time.ZoneId
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * The guided sessions: what the wearer scored against what each set of rules reports.
 * Scores corrected afterwards are read from label-corrections.json next to the export.
 */
class Labels(private val data: Dataset, dir: File) {
    private val corrections: Map<String, Int> = File(dir, "label-corrections.json").takeIf { it.isFile }?.let { file ->
        (Json.parseToJsonElement(file.readText()) as JsonArray).associate {
            it.jsonObject["windowId"]!!.jsonPrimitive.content to it.jsonObject["score"]!!.jsonPrimitive.int
        }
    }.orEmpty()

    private val variants: List<Pair<String, AnalyzerParams>> =
        listOf("Current rules" to AnalyzerParams()) +
            listOf(2.0, 3.0, 4.0, 6.0).map { "Peak ${it.f(0)}×" to AnalyzerParams(minPeakProminence = it) }

    private class Scored(val rec: Recording, val score: Int, val results: List<WindowFeatures?>)

    fun run(): String {
        val text = StringBuilder()
        val zone = ZoneId.systemDefault()
        val scored = data.recordings.filter { it.label?.startsWith("Guided: ") == true && it.hasRaw }.sortedBy { it.startMillis }.mapNotNull { rec ->
            val score = corrections[rec.id] ?: rec.rating ?: return@mapNotNull null
            val raw = rec.raw() ?: return@mapNotNull null
            Scored(rec, score, variants.map { TremorAnalyzer.analyze(raw, it.second) })
        }
        fun share(f: WindowFeatures?) = if (f == null) "n/a" else (100 * f.tremorFraction).f(0) + "%"

        text.appendLine("# Guided sessions: your scores against the rules").appendLine()
        text.appendLine("${scored.size} scored recordings. Score 0 = no tremor, 4 = severe. Each cell is the share of the recording's time reported as tremor.").appendLine()

        text.appendLine("## Summary").appendLine()
        val none = scored.filter { it.score == 0 }
        val some = scored.filter { it.score >= 1 }
        text.append(
            table(
                listOf("Rule", "Scored 0 (${none.size}): reported as tremor", "Scored 0: average time with tremor", "Scored 1 or more (${some.size}): detected", "Scored 1: average time", "Scored 2 or more: average time"),
                variants.indices.map { i ->
                    fun avg(list: List<Scored>) = list.mapNotNull { it.results[i]?.tremorFraction }.let { if (it.isEmpty()) "n/a" else (100 * it.average()).f(0) + "%" }
                    listOf(
                        variants[i].first,
                        "${none.count { it.results[i]?.tremorDetected == true }} of ${none.size}", avg(none),
                        "${some.count { it.results[i]?.tremorDetected == true }} of ${some.size}",
                        avg(scored.filter { it.score == 1 }), avg(scored.filter { it.score >= 2 }),
                    )
                },
            ),
        )
        text.appendLine()

        text.appendLine("## Every recording").appendLine()
        text.append(
            table(
                listOf("When", "Task", "Score", "Arm") + variants.map { it.first },
                scored.sortedWith(compareBy({ it.score }, { it.rec.startMillis })).map { s ->
                    val at = Instant.ofEpochMilli(s.rec.startMillis).atZone(zone)
                    listOf(
                        "%02d:%02d".format(at.hour, at.minute), s.rec.label!!.removePrefix("Guided: "), s.score.toString(),
                        s.results[0]?.context?.name?.lowercase() ?: "n/a",
                    ) + s.results.map { share(it) }
                },
            ),
        )
        return text.toString()
    }
}
