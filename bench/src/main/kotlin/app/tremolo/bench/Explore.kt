package app.tremolo.bench

import app.tremolo.shared.dsp.TremorAnalyzer
import app.tremolo.shared.model.SensorSeries
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Exploration, not a test: which properties of the raw signal differ between scored tremor and
 * everyday movement that the rules take for tremor? Works on the guided recordings only.
 */
class Explore(private val data: Dataset, dir: File) {
    private val corrections: Map<String, Int> = File(dir, "label-corrections.json").takeIf { it.isFile }?.let { file ->
        (Json.parseToJsonElement(file.readText()) as JsonArray).associate {
            it.jsonObject["windowId"]!!.jsonPrimitive.content to it.jsonObject["score"]!!.jsonPrimitive.int
        }
    }.orEmpty()

    private class Spectrum(val re: DoubleArray, val im: DoubleArray, val fs: Double, val n: Int) {
        fun hz(k: Int) = k * fs / n
    }

    private fun dft(x: DoubleArray, fs: Double): Spectrum {
        val n = x.size
        val mean = x.average()
        val re = DoubleArray(n / 2 + 1)
        val im = DoubleArray(n / 2 + 1)
        for (k in re.indices) {
            var a = 0.0
            var b = 0.0
            for (t in 0 until n) {
                val w = 2 * PI * k * t / n
                a += (x[t] - mean) * cos(w)
                b -= (x[t] - mean) * sin(w)
            }
            re[k] = a
            im[k] = b
        }
        return Spectrum(re, im, fs, n)
    }

    /** The signal with only the frequencies between [lo] and [hi] kept. */
    private fun band(s: Spectrum, n: Int, lo: Double, hi: Double): DoubleArray {
        val out = DoubleArray(n)
        for (k in 1 until s.re.size) {
            if (s.hz(k) < lo || s.hz(k) > hi) continue
            for (t in 0 until n) {
                val w = 2 * PI * k * t / n
                out[t] += 2.0 / n * (s.re[k] * cos(w) - s.im[k] * sin(w))
            }
        }
        return out
    }

    private fun rms(vararg axes: DoubleArray) = sqrt(axes.sumOf { a -> a.sumOf { it * it } / a.size })

    private fun fs(s: SensorSeries) = (s.size - 1) / ((s.timestampsNanos.last() - s.timestampsNanos.first()) / 1e9)

    private fun doubles(f: FloatArray, scale: Double) = DoubleArray(f.size) { f[it] * scale }

    /** Share of the variance on the main axis of three signals, and that axis. */
    private fun mainAxis(x: DoubleArray, y: DoubleArray, z: DoubleArray): Pair<Double, DoubleArray> {
        val a = listOf(x, y, z)
        val c = Array(3) { i -> DoubleArray(3) { j -> a[i].indices.sumOf { a[i][it] * a[j][it] } / x.size } }
        var v = doubleArrayOf(1.0, 1.0, 1.0)
        repeat(200) {
            val w = DoubleArray(3) { i -> (0..2).sumOf { j -> c[i][j] * v[j] } }
            val norm = sqrt(w.sumOf { it * it }).coerceAtLeast(1e-12)
            v = DoubleArray(3) { w[it] / norm }
        }
        val top = (0..2).sumOf { i -> v[i] * (0..2).sumOf { j -> c[i][j] * v[j] } }
        return top / (c[0][0] + c[1][1] + c[2][2]).coerceAtLeast(1e-12) to v
    }

    private class Row(val task: String, val score: Int, val cells: List<String>, val axis: DoubleArray, val still: Boolean)

    fun run(): String {
        val rows = data.recordings.filter { it.label?.startsWith("Guided: ") == true && it.hasRaw }.sortedBy { it.startMillis }.mapNotNull { rec ->
            val score = corrections[rec.id] ?: rec.rating ?: return@mapNotNull null
            val raw = rec.raw() ?: return@mapNotNull null
            val current = TremorAnalyzer.analyze(raw) ?: return@mapNotNull null
            val deg = 180 / PI
            val gFs = fs(raw.gyro)
            val aFs = fs(raw.accel)
            val g = listOf(raw.gyro.x, raw.gyro.y, raw.gyro.z).map { doubles(it, deg) }
            val a = listOf(raw.accel.x, raw.accel.y, raw.accel.z).map { doubles(it, 1000 / 9.80665) }
            val gs = g.map { dft(it, gFs) }
            val asp = a.map { dft(it, aFs) }
            val n = g[0].size
            val m = a[0].size
            val gTremor = gs.map { band(it, n, 3.0, 12.0) }
            val gSlow = gs.map { band(it, n, 0.3, 3.0) }
            val aTremor = asp.map { band(it, m, 3.0, 12.0) }
            val aSlow = asp.map { band(it, m, 0.3, 3.0) }

            // Peak of the summed spectrum in the tremor band, and how much of the band sits within half a hertz of it.
            val power = DoubleArray(gs[0].re.size) { k -> gs.sumOf { it.re[k] * it.re[k] + it.im[k] * it.im[k] } }
            val bins = power.indices.filter { gs[0].hz(it) in 3.0..12.0 }
            val peak = bins.maxBy { power[it] }
            val near = bins.filter { abs(gs[0].hz(it) - gs[0].hz(peak)) <= 0.5 }.sumOf { power[it] } / bins.sumOf { power[it] }

            // How even the shaking is from second to second.
            val perSecond = (0 until (n / gFs).toInt()).map { sec ->
                val from = (sec * gFs).toInt()
                val to = minOf(n, ((sec + 1) * gFs).toInt())
                sqrt(gTremor.sumOf { ax -> (from until to).sumOf { ax[it] * ax[it] } / (to - from) })
            }
            val unevenness = Stats.sd(perSecond) / perSecond.average()

            // How far the arm turns during the recording: spread of the direction of gravity.
            val mean = a.map { it.average() }
            val meanNorm = sqrt(mean.sumOf { it * it })
            val smooth = (m / aFs).toInt().coerceAtLeast(1)
            val turn = (0 until smooth).map { sec ->
                val from = (sec * aFs).toInt()
                val to = minOf(m, ((sec + 1) * aFs).toInt())
                val v = a.map { ax -> (from until to).sumOf { ax[it] } / (to - from) }
                val vn = sqrt(v.sumOf { it * it })
                Math.toDegrees(acos(((0..2).sumOf { v[it] * mean[it] } / (vn * meanNorm)).coerceIn(-1.0, 1.0)))
            }.max()

            val (share, axis) = mainAxis(gTremor[0], gTremor[1], gTremor[2])
            val gT = rms(*gTremor.toTypedArray())
            val gL = rms(*gSlow.toTypedArray())
            val aT = rms(*aTremor.toTypedArray())
            Row(
                rec.label!!.removePrefix("Guided: "), score,
                listOf(
                    (100 * current.tremorFraction).f(0) + "%", gs[0].hz(peak).f(1), gT.f(1), gL.f(1), (gT / gL).f(2),
                    aT.f(0), (aT / gT).f(1), rms(*aSlow.toTypedArray()).f(0), turn.f(0), (100 * near).f(0) + "%",
                    (100 * share).f(0) + "%", unevenness.f(2),
                ),
                axis, current.context.name == "REST",
            )
        }
        // The axis the clear tremor turns about, from the still recordings scored 2 or more.
        val reference = rows.filter { it.still && it.score >= 2 }.map { r -> if (r.axis[0] < 0) r.axis.map { -it } else r.axis.toList() }
            .let { list -> DoubleArray(3) { i -> list.sumOf { it[i] } / list.size.coerceAtLeast(1) } }
        val refNorm = sqrt(reference.sumOf { it * it }).coerceAtLeast(1e-12)

        val text = StringBuilder()
        text.appendLine("# Exploration: tremor against everyday movement in the guided recordings").appendLine()
        text.appendLine("Per recording, over its whole length. Shaking = 3–12 Hz, slow movement = 0.3–3 Hz. Main axis of clear tremor (still, score 2 or more): x ${(reference[0] / refNorm).f(2)}, y ${(reference[1] / refNorm).f(2)}, z ${(reference[2] / refNorm).f(2)}.").appendLine()
        text.append(
            table(
                listOf(
                    "Task", "Score", "Reported now", "Peak Hz", "Shaking (deg/s)", "Slow movement (deg/s)", "Shaking ÷ slow",
                    "Shaking, linear (mg)", "Linear ÷ rotation", "Slow, linear (mg)", "Arm turns (deg)", "Within ½ Hz of peak",
                    "On one axis", "Unevenness", "Same axis as clear tremor", "Axis x/y/z",
                ),
                rows.sortedWith(compareBy({ it.score }, { it.task })).map { r ->
                    val alike = abs((0..2).sumOf { r.axis[it] * reference[it] } / refNorm)
                    listOf(r.task, r.score.toString()) + r.cells + listOf(alike.f(2), r.axis.joinToString(" ") { it.f(2) })
                },
            ),
        )
        return text.toString()
    }
}
