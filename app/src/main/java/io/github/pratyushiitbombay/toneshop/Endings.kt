package io.github.pratyushiitbombay.toneshop

import kotlin.math.min

/**
 * "Start & ending" from More, same settings as the Mac app (web/sound.js ADDONS start/end, Engine.plan):
 * Fade in 1.5 s, Slow fade in 6 s, Swell in (starts muffled and opens up over 4 s, 0.5 s fade);
 * Fade out 1.5 s, Long fade 5 s, Echo out (the song fades over 3 s while its echoes rise and ring on), Tape stop (the last 1.5 s
 * slow down to a halt). A side with nothing picked keeps the step-1 fade switch. Fades are kept within half the tone (alerts).
 */
object Endings {
    fun apply(x: FloatArray, rate: Int, e: Extras, partFade: Boolean) {
        if (e.start.isEmpty() && e.end.isEmpty()) { if (partFade) Exporter.fade(x, rate); return }
        val frames = x.size / 2
        if (frames < 2) return
        val dur = frames.toDouble() / rate
        // The side nobody picked: the normal short fade, if the switch is on
        if (partFade) {
            val lenMs = (dur * 1000).toLong()
            for (f in 0 until frames) {
                val pos = f * 1000L / rate
                val inG = if (e.start.isEmpty()) Exporter.fadeGain(pos, lenMs).takeIf { pos < lenMs / 2 } ?: 1f else 1f
                val outG = if (e.end.isEmpty()) Exporter.fadeGain(pos, lenMs).takeIf { pos >= lenMs / 2 } ?: 1f else 1f
                val g = inG * outG
                if (g < 1f) { x[2 * f] *= g; x[2 * f + 1] *= g }
            }
        }
        var fadeOut = 0.0
        when (e.end) {
            "fade" -> fadeOut = 1.5
            "long" -> fadeOut = 5.0
            "echo" -> { echoOut(x, rate, min(3.0, dur * 0.5)); fadeOut = min(0.8, dur * 0.5) }
            "tape" -> { tapeStop(x, rate, min(1.5, dur * 0.5)); fadeOut = 0.2 }
        }
        var fadeIn = 0.0
        when (e.start) {
            "fade" -> fadeIn = 1.5
            "slow" -> fadeIn = 6.0
            "swell" -> { swell(x, rate, min(4.0, dur * 0.5)); fadeIn = 0.5 }
        }
        val fi = (min(fadeIn, dur * 0.5) * rate).toInt()
        val fo = (min(fadeOut, dur * 0.5) * rate).toInt()
        for (f in 0 until fi) { val g = f.toFloat() / fi; x[2 * f] *= g; x[2 * f + 1] *= g }
        for (k in 0 until fo) { val f = frames - 1 - k; val g = k.toFloat() / fo; x[2 * f] *= g; x[2 * f + 1] *= g }
    }

    /** The song fades out over [fo] s while echoes of it (280/560/840/1120 ms) fade in over 0.6 s and ring on. */
    private fun echoOut(x: FloatArray, rate: Int, fo: Double) {
        val src = x.copyOf()
        val frames = x.size / 2
        val dur = frames.toDouble() / rate
        val delays = intArrayOf(280, 560, 840, 1120).map { it * rate / 1000 }
        val gains = floatArrayOf(0.5f, 0.31f, 0.19f, 0.12f)
        val from = ((dur - fo) * rate).toInt().coerceAtLeast(0)
        for (f in from until frames) {
            val t = f.toDouble() / rate
            val main = ((dur - t) / fo).coerceIn(0.0, 1.0).toFloat()
            val echoG = ((t - (dur - fo)) / 0.6).coerceIn(0.0, 1.0).toFloat() * 1.4f
            for (c in 0..1) {
                var echo = 0f
                for (i in delays.indices) { val j = f - delays[i]; if (j >= 0) echo += src[2 * j + c] * gains[i] }
                x[2 * f + c] = src[2 * f + c] * main + echo * echoG
            }
        }
        Effects.limit(x, rate, 0.98f)
    }

    /** The last [t] s slow to a stop: output time τ reads the input at τ − τ²/2t (like a tape machine switched off). */
    private fun tapeStop(x: FloatArray, rate: Int, t: Double) {
        val frames = x.size / 2
        val n = (t * rate).toInt()
        if (n < 2) return
        val a0 = frames - n
        val src = x.copyOfRange(2 * a0, x.size)
        for (k in 0 until n) {
            val tau = k.toDouble() / rate
            val p = (tau - tau * tau / (2 * t)) * rate
            val i = p.toInt(); val fr = (p - i).toFloat()
            for (c in 0..1) {
                val s0 = src[2 * i.coerceIn(0, n - 1) + c]; val s1 = src[2 * (i + 1).coerceIn(0, n - 1) + c]
                x[2 * (a0 + k) + c] = s0 + (s1 - s0) * fr
            }
        }
    }

    /** Starts muffled (300 Hz) and opens up to the full sound over [s] seconds. */
    private fun swell(x: FloatArray, rate: Int, s: Double) {
        val n = min(x.size / 2, (s * rate).toInt())
        val low = x.copyOf(2 * n)
        Biquad.lowPass(rate, 300.0).run(low)
        for (f in 0 until n) {
            val a = f.toFloat() / n
            for (c in 0..1) x[2 * f + c] = x[2 * f + c] * a + low[2 * f + c] * (1 - a)
        }
    }
}
