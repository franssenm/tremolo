package app.tremolo.bench

import java.util.Locale
import kotlin.math.sqrt

object Stats {
    fun percentile(values: List<Double>, p: Double): Double {
        if (values.isEmpty()) return Double.NaN
        val sorted = values.sorted()
        val at = p * (sorted.size - 1)
        val lo = at.toInt()
        val hi = minOf(lo + 1, sorted.size - 1)
        return sorted[lo] + (at - lo) * (sorted[hi] - sorted[lo])
    }

    fun median(values: List<Double>) = percentile(values, 0.5)

    fun sd(values: List<Double>): Double {
        if (values.size < 2) return Double.NaN
        val mean = values.average()
        return sqrt(values.sumOf { (it - mean) * (it - mean) } / (values.size - 1))
    }

    fun pearson(a: List<Double>, b: List<Double>): Double {
        if (a.size < 3) return Double.NaN
        val ma = a.average()
        val mb = b.average()
        var sab = 0.0
        var saa = 0.0
        var sbb = 0.0
        for (i in a.indices) {
            sab += (a[i] - ma) * (b[i] - mb)
            saa += (a[i] - ma) * (a[i] - ma)
            sbb += (b[i] - mb) * (b[i] - mb)
        }
        return if (saa > 0 && sbb > 0) sab / sqrt(saa * sbb) else Double.NaN
    }

    /** Rank correlation, with ties sharing their average rank. */
    fun spearman(a: List<Double>, b: List<Double>): Double = pearson(ranks(a), ranks(b))

    private fun ranks(values: List<Double>): List<Double> {
        val order = values.indices.sortedBy { values[it] }
        val ranks = DoubleArray(values.size)
        var i = 0
        while (i < order.size) {
            var j = i
            while (j + 1 < order.size && values[order[j + 1]] == values[order[i]]) j++
            val rank = (i + j) / 2.0 + 1
            for (k in i..j) ranks[order[k]] = rank
            i = j + 1
        }
        return ranks.toList()
    }
}

fun Double.f(decimals: Int = 1): String = if (isNaN()) "n/a" else String.format(Locale.ROOT, "%.${decimals}f", this)

fun pct(part: Int, whole: Int): String = if (whole == 0) "n/a" else (100.0 * part / whole).f(1) + "%"

/** A Markdown table. */
fun table(header: List<String>, rows: List<List<String>>): String = buildString {
    appendLine("| " + header.joinToString(" | ") + " |")
    appendLine("|" + header.joinToString("|") { "---" } + "|")
    rows.forEach { appendLine("| " + it.joinToString(" | ") + " |") }
}
