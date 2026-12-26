package io.github.pratyushiitbombay.toneshop

import androidx.compose.ui.graphics.Color
import kotlin.math.*
import kotlin.random.Random

/**
 * What the user picked on "Shape the sound": a vibe and how much of it (0–150 %), plus extras from "More" that stack on top
 * of any vibe (vibes never change them). [mine] = name of the saved style it came from ("" = none, or changed since).
 */
data class Sound(val vibe: String = "", val amount: Int = 100, val extras: Extras = Extras(), val mine: String = "") {
    val vibeOn get() = vibe.isNotEmpty() && amount > 0
    val plain get() = !vibeOn && extras.isEmpty
    /** Short name for lists and headers: "Nightcore", "Nightcore + 2 extras", "My bass mix". */
    val label get() = mine.ifEmpty {
        val n = extras.count
        listOfNotNull(vibe.ifEmpty { null }, if (n > 0) "$n extra${if (n > 1) "s" else ""}" else null).joinToString(" + ")
    }
}

/** "More" on Shape the sound — same names and ranges as the Mac app's Quick adjust and Add-ons (web/sound.js). */
data class Extras(
    val tone: Float = 0f,    // -5 darker … +5 brighter
    val punch: Float = 0f,   // 0 … 10 hits hard
    val space: Float = 0f,   // 0 dry … 10 huge
    val width: Float = 0f,   // -5 narrow … +5 wide
    val room: String = "", val move: String = "", val device: String = "",
    val start: String = "", val end: String = "",   // Start & ending: replace the fade switch from step 1 on that side
    val mixSong: String = "", val mixFromMs: Long = 0, val mixAtMs: Long = 0, val mixDb: Float = -6f,  // Mix layer: a song on top
) {
    val count get() = listOf(abs(tone) > 0.01f, punch > 0.01f, space > 0.01f, abs(width) > 0.01f,
        room.isNotEmpty(), move.isNotEmpty(), device.isNotEmpty(), start.isNotEmpty(), end.isNotEmpty(), mixSong.isNotEmpty()).count { it }
    val isEmpty get() = count == 0
    /** The sound itself (everything but Start & ending and the Mix layer, which are added after it). */
    val shapesSound get() = copy(start = "", end = "", mixSong = "").count > 0

    companion object {
        val rooms = listOf("small" to "Small room", "bathroom" to "Bathroom", "hall" to "Concert hall", "cathedral" to "Cathedral",
            "stadium" to "Stadium", "underwater" to "Underwater", "nextdoor" to "Party next door")
        val moves = listOf("orbit" to "8D orbit", "pulse" to "Pulse", "sweep" to "Filter sweep", "swirl" to "Swirl", "stutter" to "Stutter")
        val devices = listOf("phone" to "Phone speaker", "headphones" to "Headphones", "car" to "Car", "bigspeaker" to "Big speaker")
        val starts = listOf("fade" to "Fade in", "slow" to "Slow fade in", "swell" to "Swell in")
        val ends = listOf("fade" to "Fade out", "long" to "Long fade", "echo" to "Echo out", "tape" to "Tape stop")
    }
}

/** One tile. [fx] = settings at 100 %, same names and values as the Mac app (web/sound.js VIBES). */
class Vibe(val name: String, val tab: String, val sub: String, hue: Float, chroma: Float = 0.13f, val fx: Map<String, Any>) {
    val color: Color = oklch(0.47f, chroma, hue)
}

object Vibes {
    val tabs = listOf("Popular", "Moods", "Retro", "Voice", "Fun", "Ringtone")
    val all = listOf(
        Vibe("Nightcore", "Popular", "Fast & high", 335f, fx = mapOf("speed" to 1.25, "pitch" to 4)),
        Vibe("Slowed + reverb", "Popular", "Slow, deep, echoey", 285f, fx = mapOf("speed" to 0.85, "pitch" to -3, "reverb" to 60)),
        Vibe("Sped up", "Popular", "TikTok style", 50f, fx = mapOf("speed" to 1.2, "pitch" to 3)),
        Vibe("Bass boosted", "Popular", "Heavy low end", 22f, fx = mapOf("bass" to 10, "normalize" to true)),
        Vibe("8D", "Popular", "Spins around your head", 205f, fx = mapOf("eightd" to true, "reverb" to 30)),
        Vibe("Lo-fi", "Popular", "Soft, dusty, chill", 70f, 0.05f, mapOf("lofi" to true, "speed" to 0.95, "treble" to -4, "reverb" to 25, "wobble" to 15, "crackle" to 25)),

        Vibe("Dreamy", "Moods", "Soft and floaty", 310f, fx = mapOf("chorus" to 60, "reverb" to 55, "highcut" to 7000, "treble" to -2)),
        Vibe("Chill", "Moods", "Relaxed, warm", 145f, fx = mapOf("speed" to 0.95, "pitch" to -1, "bass" to 3, "treble" to -3, "reverb" to 20)),
        Vibe("Hype", "Moods", "Loud and punchy", 30f, fx = mapOf("speed" to 1.05, "pitch" to 1, "bass" to 6, "treble" to 3, "normalize" to true)),
        Vibe("Sad", "Moods", "Slow, dark, distant", 245f, fx = mapOf("speed" to 0.9, "pitch" to -2, "treble" to -5, "reverb" to 50, "highcut" to 6000)),
        Vibe("Epic", "Moods", "Big and cinematic", 80f, fx = mapOf("bass" to 5, "treble" to 2, "reverb" to 70, "chorus" to 25)),
        Vibe("Romantic", "Moods", "Warm and close", 355f, fx = mapOf("speed" to 0.97, "bass" to 2, "treble" to -2, "reverb" to 35, "chorus" to 20)),

        Vibe("Vinyl", "Retro", "Warm, with crackle", 55f, fx = mapOf("crackle" to 55, "highcut" to 11000, "bass" to 2, "treble" to -2, "wobble" to 8)),
        Vibe("Cassette", "Retro", "Wobbly old tape", 320f, fx = mapOf("wobble" to 40, "highcut" to 9000, "treble" to -2, "crush" to 10)),
        Vibe("Old radio", "Retro", "1940s speaker", 85f, fx = mapOf("lowcut" to 400, "highcut" to 3500, "drive" to 40, "crush" to 15, "crackle" to 20)),
        Vibe("Vaporwave", "Retro", "Slow 80s dream", 330f, fx = mapOf("speed" to 0.8, "pitch" to -4, "chorus" to 50, "reverb" to 45, "highcut" to 9000)),
        Vibe("8-bit", "Retro", "Video-game crunch", 140f, fx = mapOf("crush" to 85, "lowcut" to 150)),
        Vibe("Telephone", "Retro", "Through the line", 225f, fx = mapOf("lowcut" to 500, "highcut" to 3000, "drive" to 20)),

        Vibe("Chipmunk", "Voice", "High and squeaky", 95f, fx = mapOf("pitch" to 7)),
        Vibe("Deep", "Voice", "Low and heavy", 40f, fx = mapOf("pitch" to -5)),
        Vibe("Robot", "Voice", "Metallic voice", 240f, fx = mapOf("metal" to 85, "highcut" to 8000)),
        Vibe("Choir", "Voice", "Many voices", 275f, fx = mapOf("chorus" to 90, "reverb" to 50)),
        Vibe("Megaphone", "Voice", "Loud and harsh", 25f, fx = mapOf("lowcut" to 600, "highcut" to 4000, "drive" to 70)),

        Vibe("Reversed", "Fun", "Plays backwards", 255f, fx = mapOf("reverse" to true)),
        Vibe("Wobble", "Fun", "Seasick pitch", 295f, fx = mapOf("wobble" to 85)),
        Vibe("Chopped & screwed", "Fun", "Very slow, very low", 315f, fx = mapOf("speed" to 0.7, "pitch" to -6, "echo" to true)),
        Vibe("Echo canyon", "Fun", "Shout into a valley", 60f, fx = mapOf("echo" to true, "reverb" to 40)),
        Vibe("Broken toy", "Fun", "Crunchy and wonky", 345f, fx = mapOf("crush" to 50, "wobble" to 50, "pitch" to 2)),

        Vibe("Gentle wake-up", "Ringtone", "Starts quiet, grows", 65f, fx = mapOf("fade_in" to 8, "volume" to -3, "highcut" to 8000, "reverb" to 20)),
        Vibe("Pocket loud", "Ringtone", "Cuts through noise", 15f, fx = mapOf("lowcut" to 200, "treble" to 4, "drive" to 15, "volume" to 3, "normalize" to true)),
        Vibe("Clear & bright", "Ringtone", "Crisp on phone speakers", 200f, fx = mapOf("lowcut" to 120, "treble" to 5, "normalize" to true)),
        Vibe("Calm", "Ringtone", "Soft for night", 230f, fx = mapOf("speed" to 0.95, "treble" to -5, "reverb" to 30, "volume" to -4, "fade_in" to 2)),
    )

    fun find(name: String) = all.firstOrNull { it.name == name }
    fun inTab(tab: String) = all.filter { it.tab == tab }
    fun tabOf(name: String) = find(name)?.tab
}

/** Every setting the sound engine knows. Defaults = the plain song. */
data class Fx(
    val speed: Double = 1.0, val pitch: Double = 0.0,
    val bass: Double = 0.0, val treble: Double = 0.0, val lowcut: Double = 20.0, val highcut: Double = 20000.0,
    val reverb: Double = 0.0, val chorus: Double = 0.0, val wobble: Double = 0.0, val crackle: Double = 0.0,
    val crush: Double = 0.0, val drive: Double = 0.0, val metal: Double = 0.0,
    val echo: Boolean = false, val reverse: Boolean = false, val eightd: Boolean = false, val lofi: Boolean = false,
    val normalize: Boolean = false, val volume: Double = 0.0, val fadeIn: Double = 0.0,
) {
    companion object {
        /** A vibe at an amount, like the Mac app: numbers slide from plain to the vibe's value, switches turn on from 30 %. */
        fun of(s: Sound): Fx {
            val v = Vibes.find(s.vibe) ?: return Fx()
            val a = s.amount / 100.0
            val d = Fx()
            fun n(k: String, def: Double) = (v.fx[k] as? Number)?.let { def + (it.toDouble() - def) * a } ?: def
            fun lg(k: String, def: Double) = (v.fx[k] as? Number)?.let { exp(ln(def) + (ln(it.toDouble()) - ln(def)) * a) } ?: def
            fun on(k: String) = v.fx[k] == true && (if (k == "reverse") a > 0 else a >= 0.3)
            return Fx(
                speed = n("speed", d.speed).coerceIn(0.5, 2.0), pitch = n("pitch", d.pitch).coerceIn(-12.0, 12.0),
                bass = n("bass", 0.0).coerceIn(-15.0, 15.0), treble = n("treble", 0.0).coerceIn(-15.0, 15.0),
                lowcut = lg("lowcut", d.lowcut).coerceIn(20.0, 2000.0), highcut = lg("highcut", d.highcut).coerceIn(1500.0, 20000.0),
                reverb = n("reverb", 0.0).coerceIn(0.0, 100.0), chorus = n("chorus", 0.0).coerceIn(0.0, 100.0),
                wobble = n("wobble", 0.0).coerceIn(0.0, 100.0), crackle = n("crackle", 0.0).coerceIn(0.0, 100.0),
                crush = n("crush", 0.0).coerceIn(0.0, 100.0), drive = n("drive", 0.0).coerceIn(0.0, 100.0),
                metal = n("metal", 0.0).coerceIn(0.0, 100.0),
                echo = on("echo"), reverse = on("reverse"), eightd = on("eightd"), lofi = on("lofi"), normalize = on("normalize"),
                volume = n("volume", 0.0), fadeIn = n("fade_in", 0.0),
            )
        }
    }
}

/**
 * The sound engine: works on stereo float samples (-1…1, interleaved L R) of the part, in memory.
 * Order follows a normal effects chain: time/pitch → wobble → EQ → dirt → space → movement → level.
 */
object Effects {
    fun apply(input: FloatArray, rate: Int, fx: Fx, ex: Extras = Extras()): FloatArray {
        val before = rms(input)
        var x = input
        if (fx.reverse) x = reverse(x)
        val p = 2.0.pow(fx.pitch / 12)
        if (abs(p - 1) > 0.001) x = resample(x, p)                 // pitch (and speed) up/down together
        val tempo = fx.speed / p                                     // what's left to change the speed only
        if (abs(tempo - 1) > 0.02) x = stretch(x, rate, tempo)
        if (fx.wobble > 0.5) wobble(x, rate, fx.wobble / 100)
        if (fx.lowcut > 25) Biquad.highPass(rate, fx.lowcut).run(x)
        if (fx.highcut < 19000) Biquad.lowPass(rate, fx.highcut).run(x)
        if (abs(fx.bass) > 0.1) Biquad.lowShelf(rate, 110.0, fx.bass).run(x)
        if (abs(fx.treble) > 0.1) Biquad.highShelf(rate, 4000.0, fx.treble).run(x)
        if (fx.lofi) { drive(x, 0.15); narrow(x, 0.5f) }
        if (fx.drive > 0.5) drive(x, fx.drive / 100)
        if (fx.crush > 0.5) crush(x, fx.crush / 100)
        if (fx.metal > 0.5) metal(x, rate, fx.metal / 100)
        if (fx.chorus > 0.5) x = chorus(x, rate, fx.chorus / 100)
        if (fx.echo) echo(x, rate)
        if (fx.reverb > 0.5) Reverb(rate).run(x, fx.reverb / 100)
        if (fx.eightd) eightD(x, rate)
        if (ex.shapesSound) extras(x, rate, ex)
        if (fx.crackle > 0.5) crackle(x, rate, fx.crackle / 100)
        // Filters and crunch make things quieter: bring it back to the song's loudness ([level] then turns the whole tone down if peaks would clip: clean, no squashing).
        val after = rms(x)
        if (after > 1e-5 && after < before * 0.8) gain(x, min(before / after, 4.0).toFloat())
        else if (after > before * 1.6) gain(x, (before * 1.4 / after).toFloat())   // big reverbs got too loud
        if (abs(fx.volume) > 0.05) gain(x, 10.0.pow(fx.volume / 20).toFloat())
        level(x, fx.normalize)
        if (fx.fadeIn > 0.05) {
            val n = min(x.size / 2, (fx.fadeIn * rate).toInt())
            for (f in 0 until n) { val g = f.toFloat() / n; x[2 * f] *= g; x[2 * f + 1] *= g }
        }
        return x
    }

    private fun reverse(x: FloatArray): FloatArray {
        val n = x.size / 2
        val y = FloatArray(x.size)
        for (f in 0 until n) { y[2 * f] = x[2 * (n - 1 - f)]; y[2 * f + 1] = x[2 * (n - 1 - f) + 1] }
        return y
    }

    /** Plays the samples [ratio] times faster (higher and shorter), with smooth cubic interpolation. */
    fun resample(x: FloatArray, ratio: Double): FloatArray {
        val n = x.size / 2
        val m = (n / ratio).toInt()
        val y = FloatArray(m * 2)
        for (j in 0 until m) {
            val pos = j * ratio
            val i = pos.toInt()
            val t = (pos - i).toFloat()
            for (c in 0..1) {
                val p0 = x[2 * (i - 1).coerceIn(0, n - 1) + c]; val p1 = x[2 * i.coerceIn(0, n - 1) + c]
                val p2 = x[2 * (i + 1).coerceIn(0, n - 1) + c]; val p3 = x[2 * (i + 2).coerceIn(0, n - 1) + c]
                y[2 * j + c] = p1 + 0.5f * t * (p2 - p0 + t * (2 * p0 - 5 * p1 + 4 * p2 - p3 + t * (3 * (p1 - p2) + p3 - p0)))
            }
        }
        return y
    }

    /**
     * Changes the speed without changing the pitch (WSOLA): overlapping 46 ms slices, each nudged to the spot
     * that lines up best with the one before, so there's no warble. tempo > 1 = faster/shorter.
     */
    fun stretch(x: FloatArray, rate: Int, tempo: Double): FloatArray {
        val n = x.size / 2
        val win = (rate * 0.046).toInt() and 0x7ffffffe   // even
        val hs = win / 2
        val ha = hs * tempo
        val seek = (rate * 0.012).toInt()
        val outN = (n / tempo).toInt() + win
        val y = FloatArray(outN * 2)
        val w = FloatArray(win) { (0.5 - 0.5 * cos(2 * PI * it / win)).toFloat() }
        val mono = FloatArray(n) { (x[2 * it] + x[2 * it + 1]) * 0.5f }
        var prev = 0
        var k = 0
        while (true) {
            val out = k * hs
            val nominal = (k * ha).toInt()
            if (nominal + win >= n || out + win >= outN) break
            var best = nominal
            if (k > 0) {
                val target = prev + hs // where the last slice would naturally continue
                var bestScore = Double.NEGATIVE_INFINITY
                var d = -seek
                while (d <= seek) {
                    val cand = nominal + d
                    if (cand >= 0 && cand + win < n && target + hs < n) {
                        var s = 0.0
                        var i = 0
                        while (i < hs) { s += mono[cand + i] * mono[target + i]; i += 4 }
                        if (s > bestScore) { bestScore = s; best = cand }
                    }
                    d += 2
                }
            }
            for (i in 0 until win) {
                val g = w[i]
                y[2 * (out + i)] += x[2 * (best + i)] * g
                y[2 * (out + i) + 1] += x[2 * (best + i) + 1] * g
            }
            prev = best
            k++
        }
        val len = min(outN, k * hs + hs)
        return y.copyOf(len * 2)
    }

    /** Slow pitch wobble, like warped tape: a delay that drifts back and forth. */
    private fun wobble(x: FloatArray, rate: Int, amt: Double) {
        val depth = rate * 0.0045 * amt
        val base = depth + 2
        val size = (base + depth + 4).toInt() + 1
        val buf = Array(2) { FloatArray(size) }
        var wp = 0
        for (f in 0 until x.size / 2) {
            val t = f.toDouble() / rate
            val d = base + depth * (0.7 * sin(2 * PI * 0.55 * t) + 0.3 * sin(2 * PI * 1.3 * t))
            for (c in 0..1) {
                buf[c][wp] = x[2 * f + c]
                val rp = wp - d
                val i = floor(rp).toInt()
                val fr = (rp - i).toFloat()
                val a = buf[c][((i % size) + size) % size]
                val b = buf[c][(((i + 1) % size) + size) % size]
                x[2 * f + c] = a + (b - a) * fr
            }
            wp = (wp + 1) % size
        }
    }

    private fun drive(x: FloatArray, amt: Double) {
        val k = (1 + amt * 8).toFloat()
        val norm = 1f / tanh(k)
        for (i in x.indices) x[i] = tanh(x[i] * k) * norm * (1 - 0.35f * amt.toFloat())
    }

    private fun narrow(x: FloatArray, keep: Float) {
        for (f in 0 until x.size / 2) {
            val m = (x[2 * f] + x[2 * f + 1]) * 0.5f
            x[2 * f] = m + (x[2 * f] - m) * keep; x[2 * f + 1] = m + (x[2 * f + 1] - m) * keep
        }
    }

    /** Fewer bits and a lower sample rate: the 8-bit crunch. */
    private fun crush(x: FloatArray, amt: Double) {
        val bits = 16 - amt * 12
        val q = 2.0.pow(bits - 1).toFloat()
        val hold = 1 + (amt * amt * 7).toInt()
        var l = 0f; var r = 0f
        for (f in 0 until x.size / 2) {
            if (f % hold == 0) { l = round(x[2 * f] * q) / q; r = round(x[2 * f + 1] * q) / q }
            x[2 * f] = l; x[2 * f + 1] = r
        }
    }

    /** Short ringing comb + a little ring modulation: the robot voice. */
    private fun metal(x: FloatArray, rate: Int, amt: Double) {
        val d = (rate * 0.006).toInt()
        val fb = (0.7 * amt).toFloat()
        val mix = amt.toFloat()
        val buf = Array(2) { FloatArray(d) }
        var p = 0
        for (f in 0 until x.size / 2) {
            val ring = sin(2 * PI * 60 * f / rate).toFloat()
            for (c in 0..1) {
                val dry = x[2 * f + c]
                val wet = dry + buf[c][p] * fb
                buf[c][p] = wet
                val robot = wet * (1 - 0.5f * mix + 0.5f * mix * ring)
                x[2 * f + c] = dry * (1 - mix) + robot * mix * 0.6f
            }
            p = (p + 1) % d
        }
    }

    /** Three slightly drifting copies on top of the song: wider, "many voices". */
    private fun chorus(x: FloatArray, rate: Int, amt: Double): FloatArray {
        val n = x.size / 2
        val y = x.copyOf()
        val rates = doubleArrayOf(0.25, 0.41, 0.57)
        val base = rate * 0.018
        val depth = rate * 0.004
        val mix = (0.55 * amt).toFloat()
        for ((v, lr) in rates.withIndex()) {
            val c = v % 2  // alternate sides for width
            for (f in 0 until n) {
                val d = base + depth * sin(2 * PI * lr * f / rate + v)
                val rp = f - d
                if (rp < 0) continue
                val i = rp.toInt(); val fr = (rp - i).toFloat()
                for (ch in 0..1) {
                    val s = x[2 * i + ch] + (x[2 * min(i + 1, n - 1) + ch] - x[2 * i + ch]) * fr
                    y[2 * f + ch] += s * mix * (if (ch == c) 0.45f else 0.2f)
                }
            }
        }
        gain(y, 1f / (1 + mix * 0.6f))
        return y
    }

    private fun echo(x: FloatArray, rate: Int) {
        val d = (rate * 0.33).toInt()
        for (f in d until x.size / 2) for (c in 0..1) x[2 * f + c] += x[2 * (f - d) + c] * 0.38f
    }

    /** Sound slowly circles around your head (best with headphones). */
    private fun eightD(x: FloatArray, rate: Int, hz: Double = 0.125) {
        for (f in 0 until x.size / 2) {
            val a = (sin(2 * PI * hz * f / rate) * 0.5 + 0.5) * PI / 2
            val m = (x[2 * f] + x[2 * f + 1]) * 0.5f
            x[2 * f] = (m * cos(a) * 1.3).toFloat(); x[2 * f + 1] = (m * sin(a) * 1.3).toFloat()
        }
    }

    // ---------------------------------------------------------------- "More" (same order as the Mac engine: move → tone →
    // made for → punch → room/space → width)
    private class RoomP(val size: Float, val damp: Float, val wet: Double, val lowpass: Double = 0.0, val bass: Double = 0.0,
                        val echoes: List<Pair<Double, Float>> = emptyList())
    private val rooms = mapOf(
        "small" to RoomP(0.30f, 0.30f, 0.30),
        "bathroom" to RoomP(0.62f, 0.12f, 0.38, echoes = listOf(0.007 to 0.5f, 0.013 to 0.4f, 0.019 to 0.3f)),
        "hall" to RoomP(0.86f, 0.45f, 0.32),
        "cathedral" to RoomP(0.97f, 0.60f, 0.42),
        "stadium" to RoomP(0.92f, 0.65f, 0.28, echoes = listOf(0.30 to 0.45f, 0.62 to 0.25f)),
        "underwater" to RoomP(0.70f, 0.90f, 0.45, lowpass = 650.0),
        "nextdoor" to RoomP(0.40f, 0.70f, 0.30, lowpass = 380.0, bass = 7.0),
    )

    private fun extras(x: FloatArray, rate: Int, e: Extras) {
        when (e.move) {
            "orbit" -> eightD(x, rate, 0.2)
            "pulse" -> tremolo(x, rate, 4.0, 0.6)
            "sweep" -> sweep(x, rate)
            "swirl" -> phaser(x, rate)
            "stutter" -> stutter(x, rate, 8.0)
        }
        if (abs(e.tone) > 0.01f) {
            Biquad.lowShelf(rate, 250.0, -e.tone * 0.8).run(x)
            Biquad.highShelf(rate, 4000.0, e.tone * 1.2).run(x)
        }
        when (e.device) {   // "Made for": speaker tuning
            "phone" -> { Biquad.highPass(rate, 220.0).run(x); Biquad.peaking(rate, 2500.0, 3.0).run(x); Biquad.highShelf(rate, 6000.0, 1.5).run(x) }
            "headphones" -> { Biquad.lowShelf(rate, 90.0, 2.0).run(x); Biquad.highShelf(rate, 8000.0, -1.0).run(x) }
            "car" -> { Biquad.lowShelf(rate, 70.0, 4.0).run(x); Biquad.peaking(rate, 300.0, -2.0).run(x); Biquad.highShelf(rate, 6000.0, 2.0).run(x) }
            "bigspeaker" -> { Biquad.lowShelf(rate, 60.0, 3.0).run(x); Biquad.peaking(rate, 500.0, -1.5).run(x); Biquad.highShelf(rate, 10000.0, 1.0).run(x) }
        }
        if (e.punch > 0.01f) compress(x, rate, -e.punch * 2.4, 1 + e.punch * 0.4, e.punch * 0.35)
        val r = rooms[e.room]
        if (r != null) {
            if (r.lowpass > 0) Biquad.lowPass(rate, r.lowpass).run(x)
            if (r.bass != 0.0) Biquad.lowShelf(rate, 120.0, r.bass).run(x)
            if (r.echoes.isNotEmpty()) {
                val dry = x.copyOf()
                for ((t, g) in r.echoes) { val d = (t * rate).toInt(); for (f in d until x.size / 2) for (c in 0..1) x[2 * f + c] += dry[2 * (f - d) + c] * g * 0.6f }
            }
            Reverb(rate, r.size, r.damp).mix(x, (r.wet * (1 + e.space / 10 * 1.5) * 4).toFloat())
        } else if (e.space > 0.01f) Reverb(rate, 0.80f, 0.40f).mix(x, (e.space / 10 * 0.45 * 4).toFloat())
        if (abs(e.width) > 0.01f) {
            val m = 1 + e.width * 0.2f
            for (f in 0 until x.size / 2) {
                val avg = (x[2 * f] + x[2 * f + 1]) * 0.5f
                x[2 * f] = avg + (x[2 * f] - avg) * m; x[2 * f + 1] = avg + (x[2 * f + 1] - avg) * m
            }
        }
    }

    /** Volume goes up and down [hz] times a second, by [depth]. */
    private fun tremolo(x: FloatArray, rate: Int, hz: Double, depth: Double) {
        for (f in 0 until x.size / 2) {
            val g = (1 - depth * (0.5 - 0.5 * cos(2 * PI * hz * f / rate))).toFloat()
            x[2 * f] *= g; x[2 * f + 1] *= g
        }
    }

    /** Slowly fades between the full sound and a muffled copy (8 s round trip). */
    private fun sweep(x: FloatArray, rate: Int) {
        val low = x.copyOf(); Biquad.lowPass(rate, 500.0).run(low)
        for (f in 0 until x.size / 2) {
            val s = sin(2 * PI * f / rate / 8)
            val a = (0.5 - 0.5 * s).toFloat(); val b = (0.5 + 0.5 * s).toFloat()
            for (c in 0..1) x[2 * f + c] = x[2 * f + c] * a + low[2 * f + c] * b
        }
    }

    /** Phaser: 4 all-pass stages swept by a slow wave, fed back a little — the "whooshing jet" sound. */
    private fun phaser(x: FloatArray, rate: Int) {
        for (c in 0..1) {
            val st = DoubleArray(4); var fb = 0.0
            var f = 0
            while (2 * f + c < x.size) {
                val fc = 300.0 + 1300.0 * (0.5 + 0.5 * sin(2 * PI * 0.4 * f / rate + c * 0.5))
                val t = tan(PI * fc / rate); val a = (t - 1) / (t + 1)
                var v = x[2 * f + c] * 0.6 + fb * 0.6
                for (k in 0 until 4) { val y = a * v + st[k]; st[k] = v - a * y; v = y }
                fb = v
                x[2 * f + c] = ((x[2 * f + c] * 0.6 + v) * 0.9 * 0.85).toFloat()
                f++
            }
        }
    }

    /** Rhythmic chop: a fixed one-bar pattern of 16 steps, [stepsPerSec] steps a second, short ramps at each edge. */
    private fun stutter(x: FloatArray, rate: Int, stepsPerSec: Double) {
        val pattern = intArrayOf(1, 0, 1, 1, 1, 0, 1, 0, 1, 0, 1, 1, 1, 1, 1, 0)
        for (f in 0 until x.size / 2) {
            val p = f.toDouble() / rate * stepsPerSec
            val step = floor(p).toInt() % 16; val ph = p - floor(p)
            val g = (0.1 + 0.9 * pattern[step] * minOf(1.0, 20 * ph, 20 * (1 - ph))).toFloat()
            x[2 * f] *= g; x[2 * f + 1] *= g
        }
    }

    /**
     * Compressor (both sides together, RMS): above [thresholdDb] the level rises only 1/[ratio] as fast; 10 ms attack, 120 ms release.
     * Then the whole thing is brought to the input's loudness + [louderDb] (denser = sounds harder), and the limiter catches the peaks.
     */
    private fun compress(x: FloatArray, rate: Int, thresholdDb: Double, ratio: Double, louderDb: Double) {
        val att = exp(-1.0 / (0.010 * rate)); val rel = exp(-1.0 / (0.120 * rate))
        val before = rms(x)
        var env = 0.0
        for (f in 0 until x.size / 2) {
            // Average loudness (like ffmpeg's acompressor, which the Mac app uses), not single peaks
            val l = x[2 * f].toDouble(); val r = x[2 * f + 1].toDouble(); val lvl = (l * l + r * r) / 2
            env = if (lvl > env) att * env + (1 - att) * lvl else rel * env + (1 - rel) * lvl
            val db = 10 * log10(env + 1e-12)
            val over = db - thresholdDb
            val gr = if (over > 0) over * (1 - 1 / ratio) else 0.0
            val g = 10.0.pow(-gr / 20).toFloat()
            x[2 * f] *= g; x[2 * f + 1] *= g
        }
        val after = rms(x)
        if (after > 1e-6) gain(x, (before / after * 10.0.pow(louderDb / 20)).toFloat())
        limit(x, rate, 0.98f)
    }

    /**
     * Look-ahead limiter: turns the volume down smoothly just before a peak would go over [ceiling], then back up slowly.
     * Only the gain moves (5 ms ramps, 80 ms back up), the wave itself isn't bent, so no added noise (unlike RCA-11's soft clipper).
     */
    fun limit(x: FloatArray, rate: Int, ceiling: Float) {
        val n = x.size / 2
        val w = maxOf(1, (0.005 * rate).toInt())
        val need = FloatArray(n) { f -> val p = max(abs(x[2 * f]), abs(x[2 * f + 1])); if (p > ceiling) ceiling / p else 1f }
        if (need.all { it >= 1f }) return
        // m[t] = smallest gain needed anywhere in [t, t + w] (running minimum with a queue)
        val m = FloatArray(n); val q = IntArray(n); var head = 0; var tail = 0
        var j = 0
        for (t in 0 until n) {
            while (j < n && j <= t + w) { while (tail > head && need[q[tail - 1]] >= need[j]) tail--; q[tail++] = j; j++ }
            while (q[head] < t) head++
            m[t] = need[q[head]]
        }
        // Back up slowly (80 ms), never above what's needed
        val k = (1 - exp(-1.0 / (0.080 * rate))).toFloat()
        var g = 1f
        for (t in 0 until n) { g = min(m[t], g + (1 - g) * k); m[t] = g }
        // Smooth the way down over w samples (average of the last w values stays below what each peak needs)
        var acc = 0.0
        val out = FloatArray(n)
        for (t in 0 until n) {
            acc += m[t]; if (t >= w) acc -= m[t - w]
            out[t] = (acc / minOf(t + 1, w)).toFloat()
        }
        for (t in 0 until n) { x[2 * t] *= out[t]; x[2 * t + 1] *= out[t] }
    }

    /** Vinyl dust: soft random clicks and a little hiss. Same pattern every time (fixed seed). */
    private fun crackle(x: FloatArray, rate: Int, amt: Double) {
        val rnd = Random(7)
        val chance = amt * 30.0 / rate     // about 30 clicks a second at 100 %
        var click = 0f
        for (f in 0 until x.size / 2) {
            if (rnd.nextDouble() < chance) click = ((rnd.nextFloat() * 0.25f + 0.05f) * amt.toFloat()) * (if (rnd.nextBoolean()) 1 else -1)
            val hiss = (rnd.nextFloat() - 0.5f) * 0.006f * amt.toFloat()
            x[2 * f] += click + hiss; x[2 * f + 1] += click * 0.8f + hiss
            click *= 0.6f
        }
    }

    private fun rms(x: FloatArray): Double {
        var s = 0.0
        for (v in x) s += v * v
        return sqrt(s / max(1, x.size))
    }

    fun gain(x: FloatArray, g: Float) { for (i in x.indices) x[i] *= g }

    /** Never clips. With [normalize], also brings quiet results up to full level (at most +12 dB). */
    private fun level(x: FloatArray, normalize: Boolean) {
        var peak = 0f
        for (v in x) peak = max(peak, abs(v))
        if (peak < 1e-6f) return
        val g = when {
            normalize -> min(0.95f / peak, 4f)
            peak > 0.98f -> 0.98f / peak
            else -> 1f
        }
        if (g != 1f) gain(x, g)
    }
}

/** Standard filter shapes (the RBJ audio cookbook), run on both channels. */
class Biquad(private val b0: Double, private val b1: Double, private val b2: Double, private val a1: Double, private val a2: Double) {
    fun run(x: FloatArray) {
        for (c in 0..1) {
            var x1 = 0.0; var x2 = 0.0; var y1 = 0.0; var y2 = 0.0
            var i = c
            while (i < x.size) {
                val v = x[i].toDouble()
                val y = b0 * v + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
                x2 = x1; x1 = v; y2 = y1; y1 = y
                x[i] = y.toFloat()
                i += 2
            }
        }
    }

    companion object {
        private fun make(b0: Double, b1: Double, b2: Double, a0: Double, a1: Double, a2: Double) =
            Biquad(b0 / a0, b1 / a0, b2 / a0, a1 / a0, a2 / a0)

        fun lowPass(rate: Int, f: Double): Biquad {
            val w = 2 * PI * f / rate; val al = sin(w) / (2 * 0.7071); val cw = cos(w)
            return make((1 - cw) / 2, 1 - cw, (1 - cw) / 2, 1 + al, -2 * cw, 1 - al)
        }
        fun highPass(rate: Int, f: Double): Biquad {
            val w = 2 * PI * f / rate; val al = sin(w) / (2 * 0.7071); val cw = cos(w)
            return make((1 + cw) / 2, -(1 + cw), (1 + cw) / 2, 1 + al, -2 * cw, 1 - al)
        }
        fun lowShelf(rate: Int, f: Double, db: Double): Biquad {
            val a = 10.0.pow(db / 40); val w = 2 * PI * f / rate; val cw = cos(w); val al = sin(w) / 2 * sqrt(2.0)
            val sa = 2 * sqrt(a) * al
            return make(a * ((a + 1) - (a - 1) * cw + sa), 2 * a * ((a - 1) - (a + 1) * cw), a * ((a + 1) - (a - 1) * cw - sa),
                (a + 1) + (a - 1) * cw + sa, -2 * ((a - 1) + (a + 1) * cw), (a + 1) + (a - 1) * cw - sa)
        }
        /** Bell boost/cut around [f] (width Q = 1, like the Mac engine's equalizer). */
        fun peaking(rate: Int, f: Double, db: Double, q: Double = 1.0): Biquad {
            val a = 10.0.pow(db / 40); val w = 2 * PI * f / rate; val al = sin(w) / (2 * q); val cw = cos(w)
            return make(1 + al * a, -2 * cw, 1 - al * a, 1 + al / a, -2 * cw, 1 - al / a)
        }
        fun highShelf(rate: Int, f: Double, db: Double): Biquad {
            val a = 10.0.pow(db / 40); val w = 2 * PI * f / rate; val cw = cos(w); val al = sin(w) / 2 * sqrt(2.0)
            val sa = 2 * sqrt(a) * al
            return make(a * ((a + 1) + (a - 1) * cw + sa), -2 * a * ((a - 1) + (a + 1) * cw), a * ((a + 1) + (a - 1) * cw - sa),
                (a + 1) - (a - 1) * cw + sa, 2 * ((a - 1) - (a + 1) * cw), (a + 1) - (a - 1) * cw - sa)
        }
    }
}

/** Freeverb (a well-known free room reverb): 8 damped echo loops + 4 smearing filters per side. */
class Reverb(rate: Int, private val size: Float = 0.84f, private val dampAmt: Float = 0.25f) {
    private val scale = rate / 44100.0
    private val combT = intArrayOf(1116, 1188, 1277, 1356, 1422, 1491, 1557, 1617)
    private val apT = intArrayOf(556, 441, 341, 225)
    private val combs = Array(2) { s -> Array(8) { FloatArray(((combT[it] + s * 23) * scale).toInt()) } }
    private val combPos = Array(2) { IntArray(8) }
    private val combStore = Array(2) { FloatArray(8) }
    private val aps = Array(2) { s -> Array(4) { FloatArray(((apT[it] + s * 23) * scale).toInt()) } }
    private val apPos = Array(2) { IntArray(4) }

    fun run(x: FloatArray, amt: Double) = process(x, 1f - (amt * 0.35).toFloat(), (amt * 0.9).toFloat())

    /** Rooms ("More"): the full dry sound plus the room at [wet]. */
    fun mix(x: FloatArray, wet: Float) = process(x, 1f, wet)

    private fun process(x: FloatArray, dry: Float, wet: Float) {
        val fb = size * 0.28f + 0.7f
        val damp = dampAmt * 0.4f
        for (f in 0 until x.size / 2) {
            val inp = (x[2 * f] + x[2 * f + 1]) * 0.015f
            for (s in 0..1) {
                var out = 0f
                for (k in 0 until 8) {
                    val b = combs[s][k]; val p = combPos[s][k]
                    val o = b[p]
                    combStore[s][k] = o * (1 - damp) + combStore[s][k] * damp
                    b[p] = inp + combStore[s][k] * fb
                    combPos[s][k] = (p + 1) % b.size
                    out += o
                }
                for (k in 0 until 4) {
                    val b = aps[s][k]; val p = apPos[s][k]
                    val bo = b[p]
                    b[p] = out + bo * 0.5f
                    out = bo - out
                    apPos[s][k] = (p + 1) % b.size
                }
                x[2 * f + s] = x[2 * f + s] * dry + out * wet * 3f
            }
        }
    }
}

/** CSS oklch() → Color, so tiles match the Mac app's colours exactly. */
fun oklch(l: Float, c: Float, hDeg: Float): Color {
    val h = hDeg * PI.toFloat() / 180f
    val a = c * cos(h); val b = c * sin(h)
    val l1 = (l + 0.3963377774f * a + 0.2158037573f * b).pow(3)
    val m1 = (l - 0.1055613458f * a - 0.0638541728f * b).pow(3)
    val s1 = (l - 0.0894841775f * a - 1.2914855480f * b).pow(3)
    fun g(v: Float): Float {
        val x = v.coerceIn(0f, 1f)
        return if (x <= 0.0031308f) 12.92f * x else 1.055f * x.pow(1 / 2.4f) - 0.055f
    }
    return Color(
        g(4.0767416621f * l1 - 3.3077115913f * m1 + 0.2309699292f * s1),
        g(-1.2684380046f * l1 + 2.6097574011f * m1 - 0.3413193965f * s1),
        g(-0.0041960863f * l1 - 0.7034186147f * m1 + 1.7076147010f * s1),
    )
}
