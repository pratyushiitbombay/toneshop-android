package io.github.pratyushiitbombay.toneshop

import android.util.Log
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.exceptions.AgeRestrictedContentException
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException
import org.schabi.newpipe.extractor.exceptions.GeographicRestrictionException
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.extractor.search.SearchInfo
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

/** What the user typed or pasted in the link box. */
sealed class Input {
    data class Link(val url: String) : Input()          // YouTube, SoundCloud, Bandcamp…: download directly
    data class Music(val url: String) : Input()         // Spotify / Apple Music: copy-protected, look up the song on YouTube
    data class Unsupported(val url: String) : Input()   // other sites
    data class Search(val query: String) : Input()      // plain words: search YouTube
    data object Empty : Input()
}

/** One YouTube match in the results list. */
data class Hit(val url: String, val title: String, val channel: String, val durationS: Long, val thumb: String?)

class LinkError(msg: String) : Exception(msg)

/**
 * Songs from links, with NewPipe Extractor (pure Java: no Python, no JavaScript engine to bundle).
 * Same rules as the Mac app: Spotify/Apple → read the song name → show YouTube matches to pick from.
 */
object Links {
    private const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:128.0) Gecko/20100101 Firefox/128.0"
    @Volatile private var ready = false

    fun init() {
        if (ready) return
        synchronized(this) {
            if (!ready) {
                // Results in the phone's language and country (YouTube otherwise guesses from the internet address).
                val loc = java.util.Locale.getDefault()
                NewPipe.init(Http, org.schabi.newpipe.extractor.localization.Localization.fromLocale(loc),
                    org.schabi.newpipe.extractor.localization.ContentCountry(loc.country.ifEmpty { "US" }))
                ready = true
            }
        }
    }

    /** First link in a piece of text (shared text from the YouTube app looks like "Title https://youtu.be/…"). */
    fun findUrl(text: String): String? = Regex("""https?://\S+""").find(text)?.value?.trimEnd('.', ',', ')', '"', '\'')

    fun classify(raw: String): Input {
        val t = raw.trim()
        if (t.isEmpty()) return Input.Empty
        val url = findUrl(t) ?: if (Regex("""^([a-z0-9-]+\.)+[a-z]{2,}(/\S*)?$""", RegexOption.IGNORE_CASE).matches(t)) "https://$t" else null
            ?: return Input.Search(t)
        val host = runCatching { URL(url).host.lowercase() }.getOrDefault("")
        if (host.endsWith("spotify.com") || isSpotifyShort(host) || host.endsWith("music.apple.com") || host.endsWith("itunes.apple.com")) return Input.Music(url)
        init()
        return if (runCatching { NewPipe.getServiceByUrl(url) }.isSuccess) Input.Link(url) else Input.Unsupported(url)
    }

    fun site(url: String): String {
        val h = runCatching { URL(url).host.lowercase() }.getOrDefault("")
        return when {
            h.endsWith("spotify.com") || isSpotifyShort(h) -> "Spotify"
            h.contains("apple.com") -> "Apple Music"
            h.contains("youtu") -> "YouTube"
            h.contains("soundcloud") -> "SoundCloud"
            h.contains("bandcamp") -> "Bandcamp"
            h.contains("instagram") -> "Instagram"
            h.contains("tiktok") -> "TikTok"
            h.contains("facebook") || h.contains("fb.watch") -> "Facebook"
            h == "x.com" || h.endsWith(".x.com") || h.contains("twitter") -> "X"
            else -> h.removePrefix("www.").ifEmpty { "That site" }
        }
    }

    /** Short links the Spotify app sometimes shares (spotify.link/…, spotify.app.link/…). */
    private fun isSpotifyShort(host: String) = host == "spotify.link" || host.endsWith(".spotify.link") || host == "spotify.app.link"

    /** Spotify / Apple Music page → "Song Artist", like the Mac app's musicLinkQuery. */
    fun musicQuery(url: String): String {
        if (isSpotifyShort(runCatching { URL(url).host.lowercase() }.getOrDefault(""))) {
            // The short link's page points at the real open.spotify.com address
            val page = try { Http.fetchText(url, browser = true) } catch (e: IOException) {
                throw LinkError("Couldn't reach Spotify. Check your internet connection and try again.")
            }
            val real = Regex("""https://open\.spotify\.com/[a-z-]*/?(track|album)/[A-Za-z0-9]+""").find(page)?.value
                ?: throw LinkError("Couldn't read that Spotify link. Open the song in Spotify and share it again, or type the song name.")
            return musicQuery(real)
        }
        val html = try { Http.fetchText(url, browser = false) } catch (e: IOException) {
            throw LinkError("Couldn't reach ${site(url)}. Check your internet connection and try again.")
        }
        fun grab(p: String) = Regex(p, RegexOption.IGNORE_CASE).find(html)?.groupValues?.get(1)
        var q = grab("""<meta property="og:title" content="([^"]*)"""")
        if (url.contains("spotify.com")) grab("""<title>([^<]*)</title>""")?.let { q = it }   // has the artist
        var s = q?.replace('\u00A0', ' ')?.replace("&nbsp;", " ") ?: throw LinkError("Couldn't read the song name from that link. Type the song name instead.")
        val rules = listOf(
            """\s*\|\s*Spotify\s*$""" to "", """\s+on Apple Music\s*$""" to "", """\s+-\s+Apple Music\s*$""" to "",
            """\s+-\s+(song|single|album|playlist)( and lyrics)? by\s+""" to " ", """\s+-\s+Song with Lyrics by\s+""" to " ",
            """\s+by\s+""" to " ", "&amp;" to "&", "&#x27;|&#39;" to "'", "&quot;" to "\"", "\u200E" to "",
        )
        for ((p, r) in rules) s = s.replace(Regex(p, RegexOption.IGNORE_CASE), r)
        s = s.trim()
        if (s.isEmpty() || s.equals("spotify", true) || s.equals("apple music", true)) {
            throw LinkError("Couldn't read the song name from that link. Type the song name instead.")
        }
        return s
    }

    /** YouTube video matches for [q], best first. */
    fun search(q: String): List<Hit> {
        init()
        val yt = ServiceList.YouTube
        val info = try {
            SearchInfo.getInfo(yt, yt.searchQHFactory.fromQuery(q, listOf("videos"), ""))
        } catch (e: Exception) { throw friendly(e, "YouTube") }
        return info.relatedItems.filterIsInstance<StreamInfoItem>()
            .filter { it.duration > 0 }   // live streams have no length
            .take(12)
            .map { Hit(it.url, it.name, it.uploaderName ?: "", it.duration, it.thumbnails.minByOrNull { im -> if (im.width > 0) kotlin.math.abs(im.width - 320) else 999 }?.url) }
    }

    /**
     * Downloads the audio of [url] into the library and adds it as a song.
     * [progress] gets 0–100 and a short line; [cancelled] is checked between chunks.
     */
    fun fetch(url: String, lib: Library, source: String, progress: (Int, String) -> Unit, cancelled: () -> Boolean): Song {
        init()
        val site = site(url)
        val origin = originOf(url)
        lib.findOrigin(origin)?.let { throw AlreadyHave(it) }
        progress(2, "Finding the audio…")
        val info = try { StreamInfo.getInfo(url) } catch (e: Exception) { throw friendly(e, site) }
        if (info.duration > 3 * 3600) throw LinkError("That's over 3 hours long. Pick a single song instead.")
        Log.i("Toneshop", "audio streams: " + info.audioStreams.joinToString { "${it.format?.suffix}/${it.deliveryMethod}/${it.averageBitrate}" })
        val stream = pickAudio(info.audioStreams) ?: throw LinkError("$site didn't share any sound for that link. Try a different one.")
        val ext = when (stream.format) { MediaFormat.M4A -> "m4a"; MediaFormat.MP3 -> "mp3"; MediaFormat.OPUS, MediaFormat.WEBMA, MediaFormat.WEBMA_OPUS -> "webm"; else -> "audio" }
        val id = UUID.randomUUID().toString().take(12)
        val target = File(lib.dir, "$id.$ext")
        val part = File(lib.dir, "$id.$ext.part")
        try {
            val onPct = { p: Int -> progress(5 + p * 90 / 100, "Downloading… $p%") }
            if (stream.deliveryMethod == DeliveryMethod.HLS) downloadHls(stream.content, part, onPct, cancelled)
            else download(stream.content, part, onPct, cancelled)
            if (stream.deliveryMethod == DeliveryMethod.HLS && ext == "m4a") {
                // Joined pieces are a "fragmented" MP4: Android then reads only the first piece's length. Repack it.
                progress(96, "Finishing…")
                if (!remux(part, target)) { target.delete(); if (!part.renameTo(target)) throw IOException("rename") } else part.delete()
            } else if (!part.renameTo(target)) throw IOException("rename")
            progress(97, "Adding the song…")
            // Song picture: the biggest thumbnail (saved before the song appears, so its tile shows it at once)
            runCatching {
                info.thumbnails.filter { it.width <= 1280 }.maxByOrNull { it.width * maxOf(it.height, 1) }?.url
                    ?.let { ImageCache.load(it) }?.let { lib.saveArt(id, it) }
            }.onFailure { Log.w("Toneshop", "thumbnail", it) }
            return try {
                lib.addFile(target, id, cleanTitle(info.name).ifBlank { "Song" }, source, useFileTitle = false, origin = origin)
            } catch (e: ImportError) { throw LinkError("$site sent a file Toneshop can't read. Try again, or try a different video.") }
        } catch (e: LinkError) {
            part.delete(); target.delete(); throw e
        } catch (e: AlreadyHave) {
            throw e
        } catch (e: Exception) {
            part.delete(); target.delete()
            if (cancelled()) throw LinkError("Stopped. Nothing was added.")
            Log.w("Toneshop", "download failed: $url", e)
            throw LinkError("The download broke off. Check your internet connection and try again.")
        }
    }

    /** Same video = same key, whatever the link looks like (youtu.be, ?si=…, music.youtube.com, shorts). */
    fun originOf(url: String): String = runCatching {
        val svc = NewPipe.getServiceByUrl(url)
        "${svc.serviceInfo.name.lowercase()}:" + svc.streamLHFactory.getId(url)
    }.getOrElse { "url:" + url.substringBefore('?') }

    /** "Artist - Song (Official Video) [4K]" → "Artist - Song": the name ends up in the ringtone's name. */
    fun cleanTitle(t: String): String {
        val junk = Regex(
            """\s*[(\[][^)\]]*\b(official|lyrics?|lyric video|audio|video|visuali[sz]er|remaster(ed)?|4k|hd|hq|mv|m/v)\b[^)\]]*[)\]]""",
            RegexOption.IGNORE_CASE,
        )
        var s = t.replace(junk, "")
        s = s.replace(Regex("""\s*[|｜].*$"""), "")           // "Song | Channel"
        s = s.replace(Regex("""\s{2,}"""), " ").trim()
        return s.ifBlank { t.trim() }
    }

    /** Plain downloadable audio, best quality; M4A first (plays everywhere), then Opus/WebM. */
    private fun pickAudio(list: List<AudioStream>): AudioStream? {
        val ok = list.filter { it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP && it.isUrl && !it.content.isNullOrEmpty() }
            .filter { (it.audioTrackType?.name ?: "ORIGINAL") == "ORIGINAL" }  // not dubbed tracks
            .ifEmpty { list.filter { it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP && it.isUrl } }
        fun rate(s: AudioStream) = maxOf(s.averageBitrate, s.bitrate / 1000)
        // SoundCloud only offers HLS (the song in small pieces); AAC/MP3 pieces join back into one playable file.
        val hls = list.filter { it.deliveryMethod == DeliveryMethod.HLS && it.isUrl && (it.format == MediaFormat.M4A || it.format == MediaFormat.MP3) }
        return ok.filter { it.format == MediaFormat.M4A }.maxByOrNull(::rate)
            ?: ok.filter { it.format == MediaFormat.MP3 }.maxByOrNull(::rate)
            ?: ok.maxByOrNull(::rate)
            ?: hls.maxByOrNull(::rate)
    }

    /** Copies the audio samples into a normal MP4 (no re-encoding, quality unchanged). False if anything goes wrong. */
    private fun remux(src: File, dst: File): Boolean {
        val ex = android.media.MediaExtractor()
        var mux: android.media.MediaMuxer? = null
        return try {
            ex.setDataSource(src.path)
            val track = (0 until ex.trackCount).first { ex.getTrackFormat(it).getString(android.media.MediaFormat.KEY_MIME)?.startsWith("audio/") == true }
            ex.selectTrack(track)
            val m = android.media.MediaMuxer(dst.path, android.media.MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            mux = m
            val t = m.addTrack(ex.getTrackFormat(track))
            m.start()
            val buf = java.nio.ByteBuffer.allocate(1 shl 20)
            val info = android.media.MediaCodec.BufferInfo()
            var n = 0
            while (true) {
                val size = ex.readSampleData(buf, 0)
                if (size < 0) break
                info.set(0, size, ex.sampleTime, if (ex.sampleFlags and android.media.MediaExtractor.SAMPLE_FLAG_SYNC != 0) android.media.MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
                m.writeSampleData(t, buf, info)
                n++
                ex.advance()
            }
            m.stop()
            n > 0 && dst.length() > 1000
        } catch (e: Exception) {
            Log.w("Toneshop", "remux failed", e); false
        } finally {
            runCatching { mux?.release() }
            ex.release()
        }
    }

    /** HLS: read the playlist, then fetch the init piece (if any) and every piece in order into one file. */
    private fun downloadHls(playlistUrl: String, out: File, progress: (Int) -> Unit, cancelled: () -> Boolean) {
        var base = URL(playlistUrl)
        var text = Http.fetchText(playlistUrl, browser = true)
        if (text.contains("#EXT-X-STREAM-INF")) {   // a list of qualities: take the first
            val v = text.lines().map { it.trim() }.firstOrNull { it.isNotEmpty() && !it.startsWith("#") } ?: throw IOException("empty master")
            base = URL(base, v); text = Http.fetchText(base.toString(), browser = true)
        }
        if (Regex("#EXT-X-KEY:.*METHOD=(?!NONE)").containsMatchIn(text)) throw LinkError("That song is copy-protected. Try a different link.")
        val init = Regex("""#EXT-X-MAP:.*URI="([^"]+)"""").find(text)?.groupValues?.get(1)
        val parts = text.lines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }
        if (parts.isEmpty()) throw IOException("empty playlist")
        out.outputStream().use { o ->
            fun copy(u: String) {
                val c = URL(base, u).openConnection() as HttpURLConnection
                c.connectTimeout = 15_000; c.readTimeout = 20_000; c.setRequestProperty("User-Agent", UA)
                try {
                    if (c.responseCode !in 200..299) throw IOException("HTTP ${c.responseCode}")
                    c.inputStream.use { it.copyTo(o) }
                } finally { c.disconnect() }
            }
            init?.let { copy(it) }
            parts.forEachIndexed { i, u ->
                if (cancelled()) throw LinkError("Stopped. Nothing was added.")
                copy(u)
                progress((i + 1) * 100 / parts.size)
            }
        }
    }

    /** Range requests in 2 MB chunks (YouTube slows down one long request to playback speed). */
    private fun download(url: String, out: File, progress: (Int) -> Unit, cancelled: () -> Boolean) {
        val chunk = 2L shl 20
        var done = 0L
        var total = -1L
        var tries = 0
        out.outputStream().use { o ->
            while (total < 0 || done < total) {
                if (cancelled()) throw LinkError("Stopped. Nothing was added.")
                val c = URL(url).openConnection() as HttpURLConnection
                c.connectTimeout = 15_000; c.readTimeout = 20_000
                c.setRequestProperty("User-Agent", UA)
                c.setRequestProperty("Range", "bytes=$done-${done + chunk - 1}")
                try {
                    val code = c.responseCode
                    if (code == 403 && tries < 2) { tries++; Thread.sleep(800); continue }
                    if (code !in 200..299) throw IOException("HTTP $code")
                    if (total < 0) {
                        total = c.getHeaderField("Content-Range")?.substringAfter('/')?.toLongOrNull()
                            ?: c.contentLengthLong.takeIf { code == 200 && it > 0 } ?: throw IOException("no length")
                    }
                    val buf = ByteArray(64 * 1024)
                    c.inputStream.use { inp ->
                        while (true) {
                            val n = inp.read(buf)
                            if (n < 0) break
                            o.write(buf, 0, n); done += n
                            if (cancelled()) throw LinkError("Stopped. Nothing was added.")
                        }
                    }
                    if (code == 200) total = done   // server ignored Range and sent everything
                    progress((done * 100 / total).toInt().coerceIn(0, 100))
                } finally { c.disconnect() }
            }
        }
    }

    private fun friendly(e: Exception, site: String): LinkError {
        Log.w("Toneshop", "link failed ($site)", e)
        return LinkError(when (e) {
            is AgeRestrictedContentException -> "That video is age-restricted, so $site won't share it without signing in. Try a different upload of the song."
            is GeographicRestrictionException -> "That video isn't available in your country. Try a different upload of the song."
            is ContentNotAvailableException -> "That ${if (site == "YouTube") "video" else "link"} isn't available. It may have been removed, be private or members-only."
            is ReCaptchaException -> "$site is asking for a robot check right now. Please try again in a few minutes."
            is IOException -> "Couldn't reach $site. Check your internet connection and try again."
            else -> "$site didn't hand over the audio this time. Please try again in a minute."
        })
    }

    /** The bridge NewPipe uses for all its web requests. */
    object Http : Downloader() {
        override fun execute(request: Request): Response {
            val c = URL(request.url()).openConnection() as HttpURLConnection
            c.connectTimeout = 15_000; c.readTimeout = 20_000
            c.instanceFollowRedirects = true
            c.requestMethod = request.httpMethod()
            c.setRequestProperty("User-Agent", UA)
            request.headers().forEach { (k, vs) -> if (vs.isNotEmpty()) { c.setRequestProperty(k, vs[0]); vs.drop(1).forEach { c.addRequestProperty(k, it) } } }
            request.dataToSend()?.let { body -> c.doOutput = true; c.outputStream.use { it.write(body) } }
            try {
                val code = c.responseCode
                if (code == 429) throw ReCaptchaException("reCaptcha Challenge requested", request.url())
                val body = (if (code >= 400) c.errorStream else c.inputStream)?.use { it.readBytes().decodeToString() } ?: ""
                val headers = c.headerFields.filterKeys { it != null }
                return Response(code, c.responseMessage, headers, body, c.url.toString())
            } finally { c.disconnect() }
        }

        fun fetchText(url: String, browser: Boolean): String {
            val c = URL(url).openConnection() as HttpURLConnection
            c.connectTimeout = 15_000; c.readTimeout = 20_000
            // No browser user-agent for Spotify: it then sends an empty app shell instead of the song's page.
            if (browser) c.setRequestProperty("User-Agent", UA)
            try {
                if (c.responseCode !in 200..299) throw IOException("HTTP ${c.responseCode}")
                return c.inputStream.use { it.readBytes().decodeToString() }
            } finally { c.disconnect() }
        }
    }
}
