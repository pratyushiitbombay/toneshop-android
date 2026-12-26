package io.github.pratyushiitbombay.toneshop

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.nio.ByteOrder
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/** What the user picked on step 1. */
data class Part(val startMs: Long, val lenMs: Long, val fade: Boolean) {
    val endMs get() = startMs + lenMs
}

/**
 * Cuts [part] out of a song and writes it as AAC in an .m4a file (plays everywhere on Android).
 * Decode → PCM in memory (≤ a minute, a few MB) → sound (Effects) → fades → AAC encode → MP4 mux. No ffmpeg.
 */
object Exporter {
    const val FADE_IN_MS = 300L
    const val FADE_OUT_MS = 1000L

    class ExportError(msg: String) : Exception(msg)

    /** Stereo float samples (-1…1, L R L R) of a finished tone, before encoding. */
    class Pcm(val data: FloatArray, val rate: Int) {
        val ms get() = data.size / 2 * 1000L / rate
    }

    /** Returns the tone's length in ms. */
    fun export(src: File, out: File, part: Part, sound: Sound = Sound(), maxMs: Long? = null, layerSrc: File? = null): Long {
        val t0 = System.currentTimeMillis()
        val pcm = render(src, part, sound, maxMs, layerSrc)
        val t1 = System.currentTimeMillis()
        val shorts = ShortArray(pcm.data.size) { (pcm.data[it].coerceIn(-1f, 1f) * 32767f).roundToInt().toShort() }
        encode(shorts, pcm.rate, 2, out)
        android.util.Log.i("Toneshop", "export ${pcm.ms} ms (${sound.label.ifEmpty { "plain" }}): render ${t1 - t0} ms, encode ${System.currentTimeMillis() - t1} ms, ${out.length()} bytes")
        return pcm.ms
    }

    /** The part with its sound applied, cut to [maxMs] (alerts), with the part's fades. Used by Save. */
    fun render(src: File, part: Part, sound: Sound, maxMs: Long? = null, layerSrc: File? = null): Pcm {
        val raw = decodePart(src, part)
        return finish(raw, part, sound, maxMs, layerSrc?.let { runCatching { decodeLayer(it, sound, part, raw.rate, maxMs) }.getOrNull() })
    }

    /**
     * Mix layer: the other song from [Extras.mixFromMs], just long enough to reach the tone's end (its length after the vibe's
     * speed, minus where the layer is placed), at [rate]. Its volume and placement are applied in [finish].
     */
    fun decodeLayer(src: File, sound: Sound, part: Part, rate: Int, maxMs: Long? = null): Pcm {
        val e = sound.extras
        val outMs = (part.lenMs / Fx.of(sound).speed).toLong().let { if (maxMs != null) minOf(it, maxMs) else it }
        val l = decodePart(src, Part(e.mixFromMs, maxOf(500, outMs - e.mixAtMs + 300), false))
        if (l.rate == rate) return l
        return Pcm(Effects.resample(l.data, l.rate.toDouble() / rate), rate)   // same speed and pitch, other sample rate
    }

    /** The part as plain stereo floats, no sound, no fades (the preview keeps this and re-runs [finish]). */
    fun decodePart(src: File, part: Part): Pcm {
        val (pcm, rate, ch) = decode(src, part.startMs * 1000, part.endMs * 1000)
        if (pcm.isEmpty()) throw ExportError("Couldn't read the sound in that part.")
        val frames = pcm.size / ch
        val x = FloatArray(frames * 2)
        for (f in 0 until frames) {
            val l = pcm[f * ch] / 32768f
            val r = if (ch > 1) pcm[f * ch + 1] / 32768f else l
            x[2 * f] = l; x[2 * f + 1] = r
        }
        return Pcm(x, rate)
    }

    fun finish(raw: Pcm, part: Part, sound: Sound, maxMs: Long? = null, layer: Pcm? = null): Pcm {
        val e = sound.extras
        val rate = raw.rate
        var x = if (!sound.vibeOn && !e.shapesSound) raw.data.copyOf() else Effects.apply(raw.data.copyOf(), rate, Fx.of(sound), e)
        if (layer != null && e.mixSong.isNotEmpty()) {
            // Mix layer: the other song placed at mixAtMs, at its own volume; the limiter keeps the sum from clipping
            val at = (e.mixAtMs * rate / 1000).toInt()
            val g = 10.0.pow(e.mixDb / 20.0).toFloat()
            val frames = x.size / 2
            for (f in at until frames) {
                val j = f - at
                if (2 * j + 1 >= layer.data.size) break
                x[2 * f] += layer.data[2 * j] * g; x[2 * f + 1] += layer.data[2 * j + 1] * g
            }
            Effects.limit(x, rate, 0.98f)
        }
        maxMs?.let { m -> val keep = (m * rate / 1000).toInt() * 2; if (x.size > keep) x = x.copyOf(keep) }
        Endings.apply(x, rate, e, part.fade)
        return Pcm(x, rate)
    }

    /** Linear fade in/out; shorter fades for very short parts (alerts). Used when Start & ending has nothing picked. */
    fun fadeGain(posMs: Long, lenMs: Long): Float {
        val fi = min(FADE_IN_MS, lenMs / 10)
        val fo = min(FADE_OUT_MS, lenMs / 5)
        var g = 1f
        if (fi > 0 && posMs < fi) g = posMs.toFloat() / fi
        if (fo > 0 && posMs > lenMs - fo) g = min(g, (lenMs - posMs).toFloat() / fo)
        return g.coerceIn(0f, 1f)
    }

    fun fade(x: FloatArray, rate: Int) {
        val frames = x.size / 2
        val lenMs = frames * 1000L / rate
        for (f in 0 until frames) {
            val g = fadeGain(f * 1000L / rate, lenMs)
            if (g >= 1f) continue
            x[2 * f] *= g; x[2 * f + 1] *= g
        }
    }

    private fun decode(src: File, startUs: Long, endUs: Long): Triple<ShortArray, Int, Int> {
        val ex = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            ex.setDataSource(src.path)
            val track = (0 until ex.trackCount).firstOrNull {
                ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: throw ExportError("That song has no sound track.")
            ex.selectTrack(track)
            val fmt = ex.getTrackFormat(track)
            ex.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            val c = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME)!!)
            codec = c
            c.configure(fmt, null, null, 0)
            c.start()
            var outFmt = c.outputFormat
            var rate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var inCh = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var outCh = min(inCh, 2)
            var pcm = ShortArray(0)
            var n = 0
            fun push(v: Short) {
                if (n == pcm.size) pcm = pcm.copyOf(maxOf(pcm.size * 2, 1 shl 16))
                pcm[n++] = v
            }
            val info = MediaCodec.BufferInfo()
            var inDone = false
            var done = false
            while (!done) {
                if (!inDone) {
                    val i = c.dequeueInputBuffer(0)
                    if (i >= 0) {
                        val size = ex.readSampleData(c.getInputBuffer(i)!!, 0)
                        if (size < 0 || ex.sampleTime > endUs + 200_000) {
                            c.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inDone = true
                        } else {
                            c.queueInputBuffer(i, 0, size, ex.sampleTime, 0); ex.advance()
                        }
                    }
                }
                val o = c.dequeueOutputBuffer(info, if (inDone) 10_000 else 1_000)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    outFmt = c.outputFormat
                    rate = outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    inCh = outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    outCh = min(inCh, 2)
                } else if (o >= 0) {
                    if (info.size > 0) {
                        val buf = c.getOutputBuffer(o)!!.order(ByteOrder.LITTLE_ENDIAN)
                        buf.position(info.offset); buf.limit(info.offset + info.size)
                        val isFloat = outFmt.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                            outFmt.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                        val samples = if (isFloat) info.size / 4 else info.size / 2
                        val frames = samples / inCh
                        val fb = if (isFloat) buf.asFloatBuffer() else null
                        val sb = if (isFloat) null else buf.asShortBuffer()
                        for (f in 0 until frames) {
                            val t = info.presentationTimeUs + f * 1_000_000L / rate
                            if (t < startUs) continue
                            if (t >= endUs) { done = true; break }
                            for (k in 0 until outCh) {
                                val idx = f * inCh + k
                                push(if (fb != null) (fb.get(idx).coerceIn(-1f, 1f) * 32767f).toInt().toShort() else sb!!.get(idx))
                            }
                        }
                    }
                    c.releaseOutputBuffer(o, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) done = true
                }
            }
            return Triple(pcm.copyOf(n), rate, outCh)
        } finally {
            try { codec?.stop() } catch (_: Exception) { }
            codec?.release()
            ex.release()
        }
    }

    private fun encode(pcm: ShortArray, rate: Int, ch: Int, out: File) {
        val fmt = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, rate, ch).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, 256_000)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 1 shl 16)
        }
        val enc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        out.delete()
        val mux = MediaMuxer(out.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var track = -1
        var muxing = false
        try {
            enc.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            enc.start()
            val info = MediaCodec.BufferInfo()
            var fed = 0 // samples (shorts) fed so far
            var inDone = false
            var done = false
            while (!done) {
                if (!inDone) {
                    val i = enc.dequeueInputBuffer(0)
                    if (i >= 0) {
                        val buf = enc.getInputBuffer(i)!!.order(ByteOrder.LITTLE_ENDIAN)
                        buf.clear()
                        val count = min((buf.capacity() / 2 / ch) * ch, pcm.size - fed)
                        val pts = (fed / ch).toLong() * 1_000_000L / rate
                        if (count <= 0) {
                            enc.queueInputBuffer(i, 0, 0, pts, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inDone = true
                        } else {
                            buf.asShortBuffer().put(pcm, fed, count)
                            enc.queueInputBuffer(i, 0, count * 2, pts, 0)
                            fed += count
                        }
                    }
                }
                val o = enc.dequeueOutputBuffer(info, if (inDone) 10_000 else 1_000)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    track = mux.addTrack(enc.outputFormat); mux.start(); muxing = true
                } else if (o >= 0) {
                    val isConfig = info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
                    if (info.size > 0 && !isConfig && muxing) {
                        val buf = enc.getOutputBuffer(o)!!
                        buf.position(info.offset); buf.limit(info.offset + info.size)
                        mux.writeSampleData(track, buf, info)
                    }
                    enc.releaseOutputBuffer(o, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) done = true
                }
            }
        } finally {
            try { enc.stop() } catch (_: Exception) { }
            enc.release()
            try { if (muxing) mux.stop() } catch (_: Exception) { }
            mux.release()
        }
        if (!muxing || out.length() < 1000) { out.delete(); throw ExportError("Couldn't make the tone file.") }
    }
}
