package io.github.pratyushiitbombay.toneshop

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.max

/**
 * Loudness outline of a song: [BUCKETS] values from 0 to 1. Decoded once, then cached next to the song.
 * Every moment is read (sampling changed the outline and the best part). Long songs are read in pieces at the
 * same time, and [onProgress] gets the outline so far a few times a second, so the screen can draw it as it fills in.
 */
object Waveform {
    const val BUCKETS = 400

    /** Outline + best-part picks, both cached next to the song (`<id>.peaks`, `<id>.best`). */
    class Result(val peaks: FloatArray, val best: Map<Long, List<Long>>)

    /** Outline and best parts (for [lengths]): read from the cache, or by reading the song once for both. */
    fun analyse(audio: File, cache: File, bestCache: File, durationMs: Long, lengths: List<Long>,
                onProgress: ((FloatArray) -> Unit)? = null, onOutline: ((FloatArray) -> Unit)? = null): Result {
        val cachedPeaks = readCache(cache)
        val cachedBest = BestPart.read(bestCache)
        if (cachedPeaks != null && cachedBest != null) return Result(cachedPeaks, cachedBest)
        val wantMono = durationMs in 12_000..BestPart.MAX_MS
        val t0 = System.currentTimeMillis()
        val mono = if (wantMono) Mono() else null
        // Outline already known (song opened before 0.9): show it at once, read again only for the best part
        cachedPeaks?.let { onOutline?.invoke(it) }
        val peaks = cachedPeaks ?: decode(audio, durationMs, onProgress, mono)
        if (cachedPeaks != null && mono != null) decode(audio, durationMs, null, mono)
        android.util.Log.i("Toneshop", "waveform ${durationMs / 1000}s read in ${System.currentTimeMillis() - t0}ms")
        if (cachedPeaks == null) { writeCache(cache, peaks); onOutline?.invoke(peaks) }
        val best = mono?.samples()?.let { (x, sr) -> runCatching { BestPart.analyse(x, sr, durationMs, lengths) }
            .onFailure { android.util.Log.w("Toneshop", "best part", it) }.getOrNull() } ?: emptyMap()
        BestPart.save(bestCache, best)
        return Result(peaks, best)
    }

    fun load(audio: File, cache: File, durationMs: Long, onProgress: ((FloatArray) -> Unit)? = null): FloatArray {
        readCache(cache)?.let { return it }
        val t0 = System.currentTimeMillis()
        val peaks = decode(audio, durationMs, onProgress, null)
        android.util.Log.i("Toneshop", "waveform ${durationMs / 1000}s read in ${System.currentTimeMillis() - t0}ms")
        writeCache(cache, peaks)
        return peaks
    }

    private fun writeCache(cache: File, peaks: FloatArray) {
        try {
            DataOutputStream(cache.outputStream().buffered()).use { out ->
                out.writeInt(peaks.size); peaks.forEach { out.writeFloat(it) }
            }
        } catch (_: Exception) { }
    }

    /**
     * A light mono copy of the song (~22 kHz) for the best-part finder, filled by the pieces as they're read.
     * Each output buffer is averaged in groups of `f` frames (f = round(rate / 22050)) and placed by its time.
     */
    class Mono {
        @Volatile private var data: FloatArray? = null
        var rate = 0; private set
        var factor = 1; private set
        @Synchronized fun setup(outRate: Int, durationMs: Long) {
            if (data != null) return
            factor = maxOf(1, Math.round(outRate / 22050.0).toInt())
            rate = outRate / factor
            data = FloatArray((durationMs * rate / 1000 + rate).toInt())
        }
        fun put(ptsUs: Long, frames: FloatArray, count: Int) {
            val d = data ?: return
            val start = (ptsUs * rate / 1_000_000).toInt()
            var i = 0; var o = start
            while (i + factor <= count && o < d.size) {
                var s = 0f; for (j in 0 until factor) s += frames[i + j]
                if (o >= 0) d[o] = s / factor
                i += factor; o++
            }
        }
        fun samples(): Pair<FloatArray, Int>? = data?.let { it to rate }
    }

    private fun readCache(cache: File): FloatArray? = try {
        if (!cache.exists()) null else DataInputStream(cache.inputStream().buffered()).use { inp ->
            val n = inp.readInt(); FloatArray(n) { inp.readFloat() }
        }
    } catch (_: Exception) { null }

    private fun decode(audio: File, durationMs: Long, onProgress: ((FloatArray) -> Unit)?, mono: Mono?): FloatArray {
        val total = max(1L, durationMs * 1000)
        val pieces = if (durationMs < 40_000) 1 else Runtime.getRuntime().availableProcessors().coerceIn(1, 4)
        val raw = Array(pieces) { FloatArray(BUCKETS) }
        val threads = (0 until pieces).map { k ->
            Thread {
                val from = total * k / pieces
                val to = if (k == pieces - 1) Long.MAX_VALUE else total * (k + 1) / pieces
                decodeRange(audio, total, from, to, raw[k], mono, durationMs)
            }.apply { start() }
        }
        while (threads.any { it.isAlive }) {
            threads.first { it.isAlive }.join(250)
            if (onProgress != null && threads.any { it.isAlive }) onProgress(scale(merge(raw), fill = false))
        }
        return scale(merge(raw), fill = true)
    }

    private fun merge(raw: Array<FloatArray>) = FloatArray(BUCKETS) { i -> raw.maxOf { it[i] } }

    /** To 0…1. [fill]: buckets no sound landed in copy their neighbour (only at the end: while reading they're just not read yet). */
    private fun scale(peaks: FloatArray, fill: Boolean): FloatArray {
        if (fill) for (i in 1 until BUCKETS) if (peaks[i] == 0f) peaks[i] = peaks[i - 1]
        val top = peaks.maxOrNull()?.takeIf { it > 0f } ?: return FloatArray(BUCKETS) { if (fill) 0.15f else 0.04f }
        return FloatArray(BUCKETS) { (peaks[it] / top).coerceIn(0.04f, 1f) }
    }

    /** Peaks of the sound between [from] and [to] (microseconds) into [peaks]. */
    private fun decodeRange(audio: File, total: Long, from: Long, to: Long, peaks: FloatArray, mono: Mono?, durationMs: Long) {
        val ex = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            ex.setDataSource(audio.path)
            val track = (0 until ex.trackCount).first {
                ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            }
            ex.selectTrack(track)
            if (from > 0) ex.seekTo(from, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            val fmt = ex.getTrackFormat(track)
            val c = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME)!!)
            codec = c
            c.configure(fmt, null, null, 0)
            c.start()
            var outFmt = c.outputFormat
            val info = MediaCodec.BufferInfo()
            var frames = FloatArray(0)
            var inDone = false
            var outDone = false
            while (!outDone) {
                // Hand over every free input slot, then collect every finished piece; wait only when nothing moved.
                var moved = false
                while (!inDone) {
                    val i = c.dequeueInputBuffer(0)
                    if (i < 0) break
                    moved = true
                    val n = ex.readSampleData(c.getInputBuffer(i)!!, 0)
                    // End of the file, or past this piece (a little overlap so the decoder's delay leaves no gap)
                    if (n < 0 || (to != Long.MAX_VALUE && ex.sampleTime > to + 200_000)) {
                        c.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inDone = true
                    } else {
                        c.queueInputBuffer(i, 0, n, ex.sampleTime, 0); ex.advance()
                    }
                }
                while (!outDone) {
                    val o = c.dequeueOutputBuffer(info, if (moved) 0 else 5_000)
                    if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { outFmt = c.outputFormat; continue }
                    if (o < 0) break
                    moved = true
                    val t = info.presentationTimeUs
                    if (info.size > 0 && t >= from && t < to) {
                        val b = (t.toDouble() / total * BUCKETS).toInt().coerceIn(0, BUCKETS - 1)
                        val buf = c.getOutputBuffer(o)!!
                        val m = peakOf(buf, info, outFmt)
                        if (m > peaks[b]) peaks[b] = m
                        if (mono != null) {
                            val ch = outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
                            mono.setup(outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE), durationMs)
                            val count = toMono(buf, info, outFmt, ch, frames.let { f -> if (f.size * ch < info.size / 2) FloatArray(info.size / 2 / ch).also { frames = it } else f })
                            mono.put(t, frames, count)
                        }
                    }
                    c.releaseOutputBuffer(o, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outDone = true
                }
            }
        } catch (_: Exception) {
            // Unreadable sound: a flat outline is better than no screen.
        } finally {
            try { codec?.stop() } catch (_: Exception) { }
            codec?.release()
            ex.release()
        }
    }

    /** Mixes the buffer down to mono frames in [out]; returns the frame count. */
    private fun toMono(raw: java.nio.ByteBuffer, info: MediaCodec.BufferInfo, outFmt: MediaFormat, ch: Int, out: FloatArray): Int {
        val buf = raw.duplicate().order(ByteOrder.LITTLE_ENDIAN)
        buf.position(info.offset); buf.limit(info.offset + info.size)
        val isFloat = outFmt.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
            outFmt.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
        if (isFloat) {
            val fb = buf.slice().order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer(); val n = minOf(out.size, fb.limit() / ch)
            for (i in 0 until n) { var s = 0f; for (c in 0 until ch) s += fb.get(i * ch + c); out[i] = s / ch }
            return n
        }
        val sb = buf.slice().order(ByteOrder.LITTLE_ENDIAN).asShortBuffer(); val n = minOf(out.size, sb.limit() / ch)
        for (i in 0 until n) { var s = 0; for (c in 0 until ch) s += sb.get(i * ch + c); out[i] = s / (32768f * ch) }
        return n
    }

    private fun peakOf(raw: java.nio.ByteBuffer, info: MediaCodec.BufferInfo, outFmt: MediaFormat): Float {
        val buf = raw.order(ByteOrder.LITTLE_ENDIAN)
        buf.position(info.offset); buf.limit(info.offset + info.size)
        val isFloat = outFmt.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
            outFmt.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
        var m = 0f
        if (isFloat) {
            val fb = buf.asFloatBuffer(); var k = 0
            while (k < fb.limit()) { m = max(m, abs(fb.get(k))); k += 4 }
        } else {
            val sb = buf.asShortBuffer(); var k = 0
            while (k < sb.limit()) { m = max(m, abs(sb.get(k).toInt()) / 32768f); k += 4 }
        }
        return m
    }
}
