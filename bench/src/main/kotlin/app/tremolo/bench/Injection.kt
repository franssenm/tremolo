package app.tremolo.bench

import app.tremolo.shared.model.RawWindow
import app.tremolo.shared.model.SensorSeries
import java.util.Random
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

/** Kinds of artificial tremor that are mixed into real recordings to see what is found. */
enum class TremorShape(val title: String) {
    REGULAR("regular"),
    FREQ_JITTER("frequency varies per cycle"),
    AMP_VARYING("strength varies per cycle"),
    INTERMITTENT("3 s on, 3 s off"),
    JERKY("jerky: uneven, saw-tooth"),
}

class Injected(val window: RawWindow, val onFraction: Double)

object Injection {
    private const val DEG_TO_RAD = PI / 180.0

    /**
     * Adds a tremor of [rmsDegPerSec] (measured while it is on) around [freqHz] to the
     * gyroscope of [raw]. The accelerometer is left as it was.
     */
    fun inject(raw: RawWindow, shape: TremorShape, freqHz: Double, rmsDegPerSec: Double, random: Random): Injected {
        val gyro = raw.gyro
        val n = gyro.size
        val freqSpread = when (shape) {
            TremorShape.FREQ_JITTER -> 0.12
            TremorShape.JERKY -> 0.18
            else -> 0.0
        }
        val ampSpread = when (shape) {
            TremorShape.AMP_VARYING -> 0.45
            TremorShape.JERKY -> 0.5
            else -> 0.0
        }
        val burstOffset = random.nextDouble() * 6.0
        val signal = DoubleArray(n)
        val on = BooleanArray(n)
        var phase = random.nextDouble() * 2 * PI
        var freq = freqHz
        var amp = 1.0
        for (i in 0 until n) {
            val t = (gyro.timestampsNanos[i] - gyro.timestampsNanos[0]) / 1e9
            if (i > 0) {
                val dt = (gyro.timestampsNanos[i] - gyro.timestampsNanos[i - 1]) / 1e9
                phase += 2 * PI * freq * dt
                if (phase >= 2 * PI) {
                    phase -= 2 * PI
                    // A new cycle: the wave is at zero here, so nothing jumps.
                    freq = (freqHz * (1 + freqSpread * random.nextGaussian())).coerceIn(0.5 * freqHz, 1.5 * freqHz)
                    amp = exp(ampSpread * random.nextGaussian())
                }
            }
            val wave = if (shape == TremorShape.JERKY) {
                sin(phase) + 0.35 * sin(2 * phase) + 0.15 * sin(3 * phase)
            } else {
                sin(phase)
            }
            val envelope = if (shape == TremorShape.INTERMITTENT) burstEnvelope(t + burstOffset) else 1.0
            on[i] = envelope > 0.5
            signal[i] = amp * wave * envelope
        }
        val onCount = on.count { it }
        if (onCount == 0) return Injected(raw, 0.0)
        var sum = 0.0
        for (i in 0 until n) if (on[i]) sum += signal[i] * signal[i]
        val scale = rmsDegPerSec * DEG_TO_RAD / sqrt(sum / onCount)

        // A fixed direction that is not along one axis, as a real wrist rotation would be.
        val axis = doubleArrayOf(0.8, 0.5, 0.33).let { a -> val norm = sqrt(a.sumOf { it * it }); a.map { it / norm } }
        val x = FloatArray(n) { (gyro.x[it] + scale * signal[it] * axis[0]).toFloat() }
        val y = FloatArray(n) { (gyro.y[it] + scale * signal[it] * axis[1]).toFloat() }
        val z = FloatArray(n) { (gyro.z[it] + scale * signal[it] * axis[2]).toFloat() }
        return Injected(RawWindow(raw.accel, SensorSeries(gyro.timestampsNanos, x, y, z)), onCount.toDouble() / n)
    }

    /** 3 s on and 3 s off, with quarter-second ramps. */
    private fun burstEnvelope(t: Double): Double {
        val inPeriod = t % 6.0
        val ramp = 0.25
        return when {
            inPeriod < ramp -> inPeriod / ramp
            inPeriod < 3.0 -> 1.0
            inPeriod < 3.0 + ramp -> 1.0 - (inPeriod - 3.0) / ramp
            else -> 0.0
        }
    }
}
