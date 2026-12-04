package app.tremolo.bench

import app.tremolo.shared.dsp.AnalyzerParams
import app.tremolo.shared.dsp.MovementContext
import app.tremolo.shared.dsp.TremorAnalyzer
import app.tremolo.shared.stats.Sample
import app.tremolo.shared.stats.SleepClassifier
import java.util.Random

/** Shows at which step an artificial tremor is lost when it is mixed into recordings of arm use. */
class Trace(private val data: Dataset) {
    fun run(): String {
        val text = StringBuilder()
        val passive = data.recordings.filter { it.hasRaw && it.kind == "PASSIVE" }.mapNotNull { rec ->
            val raw = rec.raw() ?: return@mapNotNull null
            TremorAnalyzer.analyze(raw)?.let { rec to it }
        }
        val asleep = SleepClassifier.split(passive.map { Sample(it.first.startMillis, it.second) }).asleep.map { it.timeMillis }.toSet()
        val random = Random(7)
        val backgrounds = passive.filter { it.first.startMillis !in asleep && it.second.context == MovementContext.ACTIVE && !it.second.tremorDetected }
            .shuffled(random).take(150)
        val variants = listOf(
            "Current rules" to AnalyzerParams(),
            "No spikiness rule" to AnalyzerParams(maxCrestFactor = 1e9),
            "No concentration rule" to AnalyzerParams(minConcentration = 0.0),
            "No harmonic rule" to AnalyzerParams(harmonicLowDominance = 1e9),
            "No minimum duration" to AnalyzerParams(minBurstSeconds = 0.5),
            "No spikiness, no concentration" to AnalyzerParams(maxCrestFactor = 1e9, minConcentration = 0.0),
        )
        text.appendLine("# Where tremor is lost during arm use").appendLine()
        text.appendLine("${backgrounds.size} recordings of arm use without tremor, each with a steady artificial tremor mixed in for the whole recording.").appendLine()
        listOf(TremorShape.REGULAR, TremorShape.JERKY).forEach { shape ->
            listOf(8.0, 16.0).forEach { amplitude ->
                val counts = variants.map { HashMap<Char, Int>() }
                val time = variants.map { ArrayList<Double>() }
                val alone = variants.map { ArrayList<Double>() }
                backgrounds.forEachIndexed { index, (rec, _) ->
                    val raw = rec.raw()!!
                    val injected = Injection.inject(raw, shape, listOf(4.0, 5.0, 6.5)[index % 3], amplitude, random)
                    variants.forEachIndexed { v, (_, params) ->
                        val f = TremorAnalyzer.analyze(injected.window, params) ?: return@forEachIndexed
                        f.segmentClasses.forEach { c -> counts[v].merge(c, 1, Int::plus) }
                        time[v] += f.tremorFraction
                        alone[v] += TremorAnalyzer.analyze(raw, params)!!.tremorFraction
                    }
                }
                text.appendLine("## ${shape.title}, ${amplitude.f(0)} deg/s").appendLine()
                val codes = listOf('T', 'S', 'H', 'B', 'I', 'Q', 'W')
                text.append(
                    table(
                        listOf("Rules", "Time counted", "Background alone") + listOf("tremor", "slow tail", "harmonic", "broadband", "spiky", "quiet", "walking").map { "Seconds judged $it" },
                        variants.mapIndexed { v, (name, _) ->
                            val total = counts[v].values.sum()
                            listOf(name, (100 * time[v].average()).f(0) + "%", (100 * alone[v].average()).f(0) + "%") + codes.map { pct(counts[v][it] ?: 0, total) }
                        },
                    ),
                )
                text.appendLine()
            }
        }
        return text.toString()
    }
}
