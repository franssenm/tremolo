package app.tremolo.bench

import app.tremolo.shared.dsp.TremorAnalyzer
import app.tremolo.shared.dsp.WindowFeatures
import app.tremolo.shared.model.RawWindow
import app.tremolo.shared.stats.Sample
import app.tremolo.shared.stats.SleepClassifier
import app.tremolo.shared.stats.TrialStatistics
import java.time.Instant
import java.time.ZoneId
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.sqrt

/**
 * Is there an arm position in which the tremor is nearly absent (a "null point")?
 *
 * The position is read from the direction of gravity on the watch, averaged over the recording.
 * All finished trials are taken together; nothing is shown per setting.
 */
class Posture(private val data: Dataset) {
    private class Check(val time: Long, val features: WindowFeatures, val tilt: Int, val roll: Int)

    /** Direction of gravity as two angles in degrees: along the forearm (x) and around it. */
    private fun angles(raw: RawWindow): Pair<Double, Double>? {
        val a = raw.accel
        if (a.size == 0) return null
        val x = a.x.average()
        val y = a.y.average()
        val z = a.z.average()
        val norm = sqrt(x * x + y * y + z * z)
        if (norm < 1e-6) return null
        return Math.toDegrees(asin((x / norm).coerceIn(-1.0, 1.0))) to Math.toDegrees(atan2(y, z))
    }

    private fun tiltBin(deg: Double) = (Math.floor((deg + 90) / 30).toInt()).coerceIn(0, 5)
    private fun rollBin(deg: Double) = Math.floorMod(Math.floor((deg + 45) / 90).toInt(), 4)
    private fun tiltName(bin: Int) = "${-90 + 30 * bin}° to ${-60 + 30 * bin}°"
    private val rollNames = listOf("screen up", "screen turned one way", "screen down", "screen turned the other way")

    fun run(): String {
        val text = StringBuilder()
        val zone = ZoneId.systemDefault()
        val now = System.currentTimeMillis()
        val finished = data.trials.filter { it.endMillis < now }.map { it.id }.toSet()
        val passive = data.recordings.filter { it.hasRaw && it.kind == "PASSIVE" && it.trialId in finished }.mapNotNull { rec ->
            val raw = rec.raw() ?: return@mapNotNull null
            val f = TremorAnalyzer.analyze(raw) ?: return@mapNotNull null
            val (tilt, roll) = angles(raw) ?: return@mapNotNull null
            Check(rec.startMillis, f, tiltBin(tilt), rollBin(roll))
        }
        val asleep = SleepClassifier.split(passive.map { Sample(it.time, it.features) }).asleep.map { it.timeMillis }.toSet()
        val usable = passive.filter { it.time !in asleep && TrialStatistics.isUsable(Sample(it.time, it.features)) }
        fun hour(c: Check) = Instant.ofEpochMilli(c.time).atZone(zone).hour
        fun share(list: List<Check>) = if (list.size < 15) "n/a" else (100 * list.map { it.features.tremorFraction }.average()).f(0) + "%"

        text.appendLine("# Arm position and time with tremor").appendLine()
        text.appendLine("All finished trials together, ${usable.size} usable hidden checks while awake. The position is the direction of gravity on the watch: the first angle is how far the forearm points up or down, the second which way the screen faces. Positions with fewer than 30 checks are left out.").appendLine()

        text.appendLine("## The guided session, to give the positions a name").appendLine()
        text.append(
            table(
                listOf("Task", "Forearm angle", "Screen"),
                data.recordings.filter { it.label?.startsWith("Guided: ") == true && it.rating != null && it.hasRaw }.mapNotNull { rec ->
                    val (tilt, roll) = rec.raw()?.let { angles(it) } ?: return@mapNotNull null
                    listOf(rec.label!!.removePrefix("Guided: "), tilt.f(0) + "° (" + tiltName(tiltBin(tilt)) + ")", rollNames[rollBin(roll)])
                },
            ),
        )
        text.appendLine()

        fun section(title: String, list: List<Check>) {
            text.appendLine("## $title").appendLine()
            text.appendLine("${list.size} checks, time with tremor over all of them: ${share(list)}.").appendLine()
            val cells = list.groupBy { it.tilt to it.roll }.filter { it.value.size >= 30 }.entries.sortedBy { e -> e.value.map { it.features.tremorFraction }.average() }
            text.append(
                table(
                    listOf("Forearm angle", "Screen", "Checks", "Time with tremor", "Checks with tremor", "Same position before 20:00", "Checks before 20:00"),
                    cells.map { (key, c) ->
                        val day = c.filter { hour(it) < 20 }
                        listOf(tiltName(key.first), rollNames[key.second], c.size.toString(), share(c), pct(c.count { it.features.tremorDetected }, c.size), share(day), day.size.toString())
                    },
                ),
            )
            text.appendLine()
        }
        section("Arm still", usable.filter { it.features.context.name == "REST" })
        section("Arm in use", usable.filter { it.features.context.name == "ACTIVE" })
        return text.toString()
    }
}
