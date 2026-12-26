package io.github.pratyushiitbombay.toneshop

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.*

/**
 * "Find the best part", ported from the Mac app (web/analysis.js): beat tracking (spectral flux → tempo by autocorrelation
 * around 120 BPM → Ellis dynamic-programming beats), then every window is scored by loudness + how closely its chords
 * come back elsewhere (the chorus) + a loudness jump at its start, minus intro/outro. Starts snap to beats. Top 3, apart.
 * Input: mono samples at ~22 kHz (collected while the waveform is read).
 */
object BestPart {
    /** Longest song analysed (longer: the loudest stretch is used, to keep memory small). */
    const val MAX_MS = 15 * 60_000L

    /** Picks (start ms, best first) for each length in [lengths]. Empty list = no clear highlight. */
    fun analyse(x: FloatArray, sr: Int, durationMs: Long, lengths: List<Long>): Map<Long, List<Long>> {
        val t0 = System.currentTimeMillis()
        val beats = beats(x, sr)
        val out = lengths.associateWith { len ->
            if (len > durationMs * 0.6) emptyList()
            else bestParts(x, sr, beats, len / 1000.0).map { (it * 1000).roundToLong().coerceIn(0, maxOf(0, durationMs - len)) }
        }
        android.util.Log.i("Toneshop", "best part: ${beats.size} beats, ${System.currentTimeMillis() - t0} ms, $out")
        return out
    }

    fun save(f: File, picks: Map<Long, List<Long>>) = runCatching {
        val o = JSONObject(); picks.forEach { (k, v) -> o.put(k.toString(), JSONArray(v)) }
        f.writeText(o.toString())
    }

    fun read(f: File): Map<Long, List<Long>>? = runCatching {
        if (!f.exists()) return null
        val o = JSONObject(f.readText())
        o.keys().asSequence().associate { k -> k.toLong() to o.getJSONArray(k).let { a -> (0 until a.length()).map { a.getLong(it) } } }
    }.getOrNull()

    // ------------------------------------------------------------------ FFT (in place, radix 2)
    private class FFT(val n: Int) {
        private val rev = IntArray(n)
        private val cos = FloatArray(n / 2)
        private val sin = FloatArray(n / 2)
        init {
            val levels = Integer.numberOfTrailingZeros(n)
            for (i in 0 until n) { var r = 0; for (b in 0 until levels) r = r or (((i shr b) and 1) shl (levels - 1 - b)); rev[i] = r }
            for (i in 0 until n / 2) { cos[i] = cos(2 * PI * i / n).toFloat(); sin[i] = sin(2 * PI * i / n).toFloat() }
        }
        fun run(re: FloatArray, im: FloatArray) {
            for (i in 0 until n) { val j = rev[i]; if (j > i) { var t = re[i]; re[i] = re[j]; re[j] = t; t = im[i]; im[i] = im[j]; im[j] = t } }
            var size = 2
            while (size <= n) {
                val half = size shr 1; val step = n / size
                var i = 0
                while (i < n) {
                    var k = 0
                    for (j in 0 until half) {
                        val a = i + j; val b = a + half
                        val tr = re[b] * cos[k] + im[b] * sin[k]
                        val ti = -re[b] * sin[k] + im[b] * cos[k]
                        re[b] = re[a] - tr; im[b] = im[a] - ti
                        re[a] += tr; im[a] += ti
                        k += step
                    }
                    i += size
                }
                size = size shl 1
            }
        }
    }

    private fun hann(n: Int) = FloatArray(n) { (0.5 - 0.5 * cos(2 * PI * it / n)).toFloat() }

    // ------------------------------------------------------------------ beats
    /** Beat times in seconds. */
    fun beats(x: FloatArray, sr: Int): DoubleArray {
        val n = 2048; val h = 512
        val nF = maxOf(0, (x.size - n) / h + 1)
        if (nF < 50) return DoubleArray(0)
        val fft = FFT(n); val win = hann(n)
        val re = FloatArray(n); val im = FloatArray(n); val prev = FloatArray(n / 2)
        val onset = FloatArray(nF)
        val kMax = minOf(n / 2, (8000.0 * n / sr).roundToInt())
        val kLow = (250.0 * n / sr).roundToInt(); val lowWeight = 15f
        for (f in 0 until nF) {
            val o = f * h
            for (i in 0 until n) { re[i] = x[o + i] * win[i]; im[i] = 0f }
            fft.run(re, im)
            var flux = 0f
            for (k in 1 until kMax) {
                val lm = ln(1 + 100 * hypot(re[k], im[k]))
                val d = lm - prev[k]
                if (d > 0) flux += if (k < kLow) d * lowWeight else d
                prev[k] = lm
            }
            onset[f] = flux
        }
        val fps = sr.toDouble() / h
        // Remove the slow trend (local mean over ~1 s), keep the positive part, normalise.
        val w = (fps / 2).roundToInt()
        val env = FloatArray(nF)
        var acc = 0.0
        for (i in 0 until nF + w) {
            if (i < nF) acc += onset[i]
            if (i - 2 * w - 1 >= 0) acc -= onset[i - 2 * w - 1]
            val c = i - w
            if (c in 0 until nF) {
                val cnt = minOf(nF, c + w + 1) - maxOf(0, c - w)
                env[c] = maxOf(0.0, onset[c] - acc / cnt).toFloat()
            }
        }
        val mean = env.average()
        val sd = sqrt(env.sumOf { (it - mean).pow(2) } / nF).takeIf { it > 0 } ?: 1.0
        for (i in 0 until nF) env[i] = (env[i] / sd).toFloat()

        // Tempo: autocorrelation over 60–200 BPM, weighted toward ~120 BPM.
        val lagMin = floor(60.0 / 200 * fps).toInt(); val lagMax = ceil(fps).toInt()
        if (lagMax + 2 >= nF) return DoubleArray(0)
        val ac = DoubleArray(lagMax + 2)
        for (l in maxOf(1, lagMin - 1)..lagMax + 1) {
            var s = 0.0
            for (i in l until nF) s += env[i] * env[i - l]
            ac[l] = s / (nF - l)
        }
        var best = lagMin; var bestScore = Double.NEGATIVE_INFINITY
        for (l in lagMin..lagMax) {
            val bpm = 60 * fps / l
            val prior = exp(-0.5 * (log2(bpm / 120) / 0.9).pow(2))
            val sc = ac[l] * prior
            if (sc > bestScore) { bestScore = sc; best = l }
        }
        val a = ac[best - 1]; val b = ac[best]; val c = ac[best + 1]
        val shift = if (a - 2 * b + c != 0.0) 0.5 * (a - c) / (a - 2 * b + c) else 0.0
        val period = best + shift.coerceIn(-0.5, 0.5)

        // Dynamic-programming beat tracking.
        val tight = 100.0
        val score = DoubleArray(nF); val back = IntArray(nF) { -1 }
        for (t in 0 until nF) {
            val lo = maxOf(0, floor(t - 2 * period).toInt()); val hi = floor(t - period / 2).toInt()
            var m = 0.0; var arg = -1
            for (p in lo..hi) {
                val sc = score[p] - tight * ln((t - p) / period).pow(2)
                if (arg < 0 || sc > m) { m = sc; arg = p }
            }
            score[t] = env[t] + (if (arg >= 0) m else 0.0)
            back[t] = arg
        }
        var end = nF - 1; var endScore = Double.NEGATIVE_INFINITY
        for (t in maxOf(0, floor(nF - 2 * period).toInt()) until nF) if (score[t] > endScore) { endScore = score[t]; end = t }
        val frames = ArrayList<Int>()
        var t = end
        while (t >= 0) { frames.add(t); t = back[t] }
        frames.reverse()
        // A sound starting at time T raises the flux most when it is ~3/4 into the analysis window.
        return DoubleArray(frames.size) { (frames[it] * h + 0.75 * n) / sr }
    }

    // ------------------------------------------------------------------ best part
    /** Start times (s) of up to 3 catchy windows of [len] seconds, best first. */
    fun bestParts(x: FloatArray, sr: Int, beats: DoubleArray, len: Double): List<Double> {
        val n = 4096; val h = (sr * 0.25).roundToInt(); val fps = sr.toDouble() / h
        val nF = maxOf(0, (x.size - n) / h + 1)
        val w = maxOf(4, (len * fps).roundToInt())
        if (nF < w + 4) return emptyList()
        val fft = FFT(n); val win = hann(n)
        val re = FloatArray(n); val im = FloatArray(n)
        val kLo = maxOf(1, (55.0 * n / sr).roundToInt()); val kHi = minOf(n / 2, (5000.0 * n / sr).roundToInt())
        val pc = IntArray(n / 2)
        for (k in kLo until kHi) pc[k] = (((12 * log2(k.toDouble() * sr / n / 440)).roundToInt() + 69) % 12 + 12) % 12
        val chroma = FloatArray(nF * 12); val energy = FloatArray(nF)
        for (f in 0 until nF) {
            val o = f * h
            var e = 0.0
            for (i in 0 until n) { val v = x[o + i]; e += v * v; re[i] = v * win[i]; im[i] = 0f }
            energy[f] = log10(sqrt(e / n) + 1e-5).toFloat()
            fft.run(re, im)
            val base = f * 12
            for (k in kLo until kHi) chroma[base + pc[k]] += sqrt(hypot(re[k], im[k]))
            var nn = 0f; for (j in 0 until 12) nn += chroma[base + j] * chroma[base + j]
            val norm = sqrt(nn).takeIf { it > 0 } ?: 1f
            for (j in 0 until 12) chroma[base + j] /= norm
        }
        // Repetition: best match of window i with any window at least half a window away (diagonal sums).
        val nW = nF - w + 1
        val rep = FloatArray(nW); val minLag = maxOf(2, (w / 2.0).roundToInt())
        val sim = FloatArray(nF)
        for (l in minLag until nF - w + 1) {
            val m = nF - l
            for (i in 0 until m) {
                var d = 0f; val a = i * 12; val b = (i + l) * 12
                for (j in 0 until 12) d += chroma[a + j] * chroma[b + j]
                sim[i] = d
            }
            var acc = 0f
            for (i in 0 until m) {
                acc += sim[i]
                if (i >= w) acc -= sim[i - w]
                if (i >= w - 1) {
                    val s = i - w + 1; val v = acc / w
                    if (v > rep[s]) rep[s] = v
                    if (s + l < nW && v > rep[s + l]) rep[s + l] = v
                }
            }
        }
        // Loudness: window mean of log energy.
        val loud = FloatArray(nW)
        var acc = 0.0
        for (i in 0 until nF) { acc += energy[i]; if (i >= w) acc -= energy[i - w]; if (i >= w - 1) loud[i - w + 1] = (acc / w).toFloat() }
        fun z(a: FloatArray): (Float) -> Double {
            val m = a.average(); val sd = sqrt(a.sumOf { (it - m).pow(2) } / a.size).takeIf { it > 0 } ?: 1.0
            return { v -> (v - m) / sd }
        }
        // Section start: louder just after the cut than just before it (the chorus kicking in).
        val p = DoubleArray(nF + 1)
        for (i in 0 until nF) p[i + 1] = p[i] + energy[i]
        val k = maxOf(2, (4 * fps).roundToInt())
        fun mean(a: Int, b: Int): Double {
            val lo = maxOf(0, a); val hi = minOf(nF, b)
            return (p[hi] - p[lo]) / maxOf(1, hi - lo)
        }
        val jump = FloatArray(nW) { i -> if (i < 1) 0f else (mean(i, i + k) - mean(i - k, i)).toFloat() }
        val zr = z(rep); val zl = z(loud); val zj = z(jump)
        val dur = x.size.toDouble() / sr
        fun score(i: Int): Double {
            val t = i / fps
            val intro = if (t < dur * 0.08) 0.8 else 0.0         // songs rarely open with the hook
            val outro = if (t + len > dur * 0.97) 0.8 else 0.0   // or end on it
            return zl(loud[i]) + 1.2 * zr(rep[i]) + 0.5 * zj(jump[i]) - intro - outro
        }
        // Candidate starts: on beats when there are enough (clean cuts), else every frame.
        data class Cand(val t: Double, val i: Int, var score: Double = 0.0)
        val starts = ArrayList<Cand>()
        if (beats.size > 8) for (b in beats) { val i = (b * fps).roundToInt(); if (i in 0 until nW) starts.add(Cand(b, i)) }
        if (starts.size < 3) for (i in 0 until nW) starts.add(Cand(i / fps, i))
        starts.forEach { it.score = score(it.i) }
        starts.sortByDescending { it.score }
        val picks = ArrayList<Cand>()
        for (c in starts) {
            if (picks.all { abs(it.t - c.t) >= len * 0.75 }) picks.add(c)
            if (picks.size == 3) break
        }
        return picks.map { it.t }
    }
}
