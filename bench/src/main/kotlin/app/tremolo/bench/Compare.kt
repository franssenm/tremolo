package app.tremolo.bench

import app.tremolo.shared.dsp.AnalyzerParams
import app.tremolo.shared.dsp.MovementContext
import app.tremolo.shared.dsp.TremorAnalyzer
import app.tremolo.shared.dsp.WindowFeatures
import app.tremolo.shared.stats.Sample
import app.tremolo.shared.stats.SleepClassifier
import java.util.Random

/** The candidate rules under test, next to the current ones. */
val candidateRules: List<Pair<String, AnalyzerParams>> =
    listOf("Current rules" to AnalyzerParams()) +
        listOf(0.5, 0.7, 1.0, 1.5).map { "Shaking at least ${it.f(1)}× slow movement" to AnalyzerParams(minTremorToSlowRatio = it) }

/**
 * Sets candidate rules next to the current ones on the same three tests: the wearer's own
 * hidden checks, artificial tremor mixed into them, and the PADS open dataset.
 */
class Compare(private val data: Dataset, private val pads: Pads) {
    private val variants = candidateRules

    private val text = StringBuilder()

    private fun h(title: String) {
        text.appendLine().appendLine("## $title").appendLine()
    }

    private fun p(line: String) {
        text.appendLine(line).appendLine()
    }

    private fun rows(header: List<String>, cells: (AnalyzerParams) -> List<String>) {
        text.append(table(listOf("Rule") + header, variants.map { (name, params) -> listOf(name) + cells(params) }))
        p("")
    }

    fun run(): String {
        text.appendLine("# A shaking-against-slow-movement rule against the current rules")
        p("The candidate adds one rule to the current ones: a 4-second piece only counts as tremor when the shaking (3–12 Hz) is at least a set multiple of the slow arm movement (0.3–3 Hz) in that piece. Everything else is unchanged. All settings and trials are taken together; nothing is shown per setting.")
        own()
        open()
        return text.toString()
    }

    private class Own(val rec: Recording, val current: WindowFeatures)

    private fun own() {
        val passive = data.recordings.filter { it.hasRaw && it.kind == "PASSIVE" }.mapNotNull { rec ->
            val raw = rec.raw() ?: return@mapNotNull null
            TremorAnalyzer.analyze(raw)?.let { Own(rec, it) }
        }
        val asleepTimes = SleepClassifier.split(passive.map { Sample(it.rec.startMillis, it.current) }).asleep.map { it.timeMillis }.toSet()
        val asleep = passive.filter { it.rec.startMillis in asleepTimes }
        val awake = passive.filter { it.rec.startMillis !in asleepTimes }
        val still = awake.filter { it.current.context == MovementContext.REST }
        val inUse = awake.filter { it.current.context == MovementContext.ACTIVE }

        h("1. Your own hidden checks")
        p("${asleep.size} asleep, ${still.size} awake with the arm still, ${inUse.size} awake with the arm in use. Asleep there should be none. For the other two the true figure is not known; they show how much the answer moves.")
        fun share(list: List<Own>, params: AnalyzerParams): String {
            val features = list.mapNotNull { TremorAnalyzer.analyze(it.rec.raw()!!, params) }
            return pct(features.count { it.tremorDetected }, features.size) + " / " + (100 * features.map { it.tremorFraction }.average()).f(1) + "%"
        }
        rows(listOf("Asleep: checks / time with tremor", "Arm still", "Arm in use")) { params ->
            listOf(share(asleep, params), share(still, params), share(inUse, params))
        }

        h("2. Artificial tremor mixed into your recordings")
        p("Backgrounds are recordings in which the current rules found no tremor. Shown: the share of the artificial tremor's time that was counted (100% is right), averaged over regular, varying, intermittent and jerky tremor. The column at 0 is the background alone and should stay near 0%.")
        val random = Random(7)
        val sets = listOf("asleep" to asleep, "arm still" to still, "arm in use" to inUse).map { (name, list) ->
            name to list.filter { !it.current.tremorDetected }.shuffled(random).take(60)
        }
        val amplitudes = listOf(0.0, 4.0, 8.0, 16.0)
        val freqs = listOf(4.0, 5.0, 6.5)
        // The same artificial tremors for every rule.
        val results = variants.associate { it.first to HashMap<String, ArrayList<Double>>() }
        val jerky = variants.associate { it.first to HashMap<String, ArrayList<Double>>() }
        sets.forEach { (name, backgrounds) ->
            backgrounds.forEachIndexed { index, item ->
                val raw = item.rec.raw()!!
                amplitudes.forEach { amplitude ->
                    val shapes = if (amplitude == 0.0) listOf(TremorShape.REGULAR) else TremorShape.entries
                    shapes.forEach { shape ->
                        val injected = if (amplitude == 0.0) Injected(raw, 1.0) else Injection.inject(raw, shape, freqs[index % freqs.size], amplitude, random)
                        variants.forEach { (variant, params) ->
                            val features = TremorAnalyzer.analyze(injected.window, params) ?: return@forEach
                            val ratio = features.tremorFraction / injected.onFraction
                            results.getValue(variant).getOrPut("$name@$amplitude") { ArrayList() } += ratio
                            if (shape == TremorShape.JERKY) jerky.getValue(variant).getOrPut("$name@$amplitude") { ArrayList() } += ratio
                        }
                    }
                }
            }
        }
        sets.forEach { (name, backgrounds) ->
            p("**Background: $name** (${backgrounds.size} recordings)")
            text.append(
                table(
                    listOf("Rule") + amplitudes.map { "${it.f(0)} deg/s" } + listOf("jerky only, 8 deg/s"),
                    variants.map { (variant, _) ->
                        listOf(variant) + amplitudes.map { a -> (100 * results.getValue(variant).getValue("$name@$a").average()).f(0) + "%" } +
                            listOf((100 * jerky.getValue(variant).getValue("$name@8.0").average()).f(0) + "%")
                    },
                ),
            )
            p("")
        }
    }

    private class Open(val subject: String, val condition: String, val kind: String, val features: List<WindowFeatures?>)

    private fun open() {
        h("3. The PADS open dataset")
        val all = ArrayList<Open>()
        pads.each { subject, condition, task, _, window ->
            all += Open(subject, condition, pads.categories[task] ?: "?", variants.map { TremorAnalyzer.analyze(window, it.second) })
        }
        p("${all.size} recordings. Healthy people should rarely be reported; people with essential tremor often. The stomping task is the one in which the current rules report half of the healthy people.")
        fun flagged(v: Int, condition: String, kind: String): String {
            val list = all.filter { it.condition == condition && it.kind == kind }.mapNotNull { it.features[v] }
            return pct(list.count { it.tremorDetected }, list.size)
        }
        val kinds = listOf("rest", "posture", "movement", "entrainment")
        val names = listOf("rest", "posture", "movement", "stomping")
        text.append(
            table(
                listOf("Rule") + names.map { "Healthy: $it" } + names.map { "Essential tremor: $it" },
                variants.mapIndexed { v, (variant, _) ->
                    listOf(variant) + kinds.map { flagged(v, "Healthy", it) } + kinds.map { flagged(v, "Essential Tremor", it) }
                },
            ),
        )
        p("")
        p("How well each group is told apart from healthy people, per person, over the rest and posture tasks (0.5 = coin toss, 1.0 = always):")
        fun scores(v: Int, condition: String) = all.filter { it.condition == condition && it.kind in setOf("rest", "posture") }
            .groupBy { it.subject }.values.map { list -> list.mapNotNull { it.features[v]?.tremorFraction }.average() }
        val groups = listOf("Essential Tremor", "Parkinson's", "Other Movement Disorders")
        text.append(
            table(
                listOf("Rule") + groups,
                variants.mapIndexed { v, (variant, _) ->
                    listOf(variant) + groups.map { pads.auc(scores(v, it), scores(v, "Healthy")).f(2) }
                },
            ),
        )
        p("")
    }
}
