package io.github.pratyushiitbombay.toneshop

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/** One song the user brought in. The file lives in the app's own folder (files/library/<id>.<ext>). */
data class Song(
    val id: String,
    val title: String,
    val source: String,      // "phone" for now; "youtube", "spotify"… later
    val durationMs: Long,
    val fileName: String,
    val added: Long,
    val origin: String = "",  // where it came from, to spot the same song added twice: "yt:<id>", "url:<link>", "file:<name>:<size>"
)

/** The user's songs: files/library/ + index.json. Newest first. */
class Library(private val ctx: Context) {
    val dir = File(ctx.filesDir, "library").apply { mkdirs() }
    private val index = File(dir, "index.json")

    var songs: List<Song> = load()
        private set

    init { cleanUp() }

    fun file(song: Song) = File(dir, song.fileName)
    fun peaksFile(song: Song) = File(dir, song.id + ".peaks")
    /** Song picture (square JPEG): the video thumbnail for links, the cover inside the file for songs from the phone. */
    fun artFile(song: Song) = File(dir, song.id + ".jpg")
    fun bestFile(song: Song) = File(dir, song.id + ".best")

    /** Saves [bmp] as the picture of song [id]: black bars trimmed, centre square, 256 px. */
    fun saveArt(id: String, bmp: android.graphics.Bitmap) {
        val sq = Art.square(bmp) ?: return
        val tmp = File(dir, "$id.jpg.tmp")
        tmp.outputStream().use { sq.compress(android.graphics.Bitmap.CompressFormat.JPEG, 88, it) }
        tmp.renameTo(File(dir, "$id.jpg"))
    }
    fun find(id: String) = songs.firstOrNull { it.id == id }
    fun findOrigin(origin: String) = if (origin.isEmpty()) null else songs.firstOrNull { it.origin == origin }

    /** Takes the song off the list but keeps its file until [purge], so Undo can bring it back. */
    fun remove(song: Song) { songs = songs.filter { it.id != song.id }; save() }
    fun restore(song: Song) { if (find(song.id) == null) { songs = (songs + song).sortedByDescending { it.added }; save() } }
    fun purge(song: Song) {
        if (find(song.id) != null) return
        file(song).delete(); peaksFile(song).delete(); artFile(song).delete(); bestFile(song).delete()
    }

    /** Files no song points to (a removed song whose Undo never came, a broken download): delete them. */
    private fun cleanUp() {
        val keep = songs.flatMap { listOf(it.fileName, it.id + ".peaks", it.id + ".jpg", it.id + ".best") }.toSet() + setOf("index.json")
        dir.listFiles()?.filter { it.name !in keep && System.currentTimeMillis() - it.lastModified() > 60_000 }?.forEach { it.delete() }
    }

    /** Copies a picked or shared file into the library. Throws [ImportError] with a friendly message. */
    fun importUri(uri: Uri, source: String = "phone"): Song {
        val name = displayName(uri) ?: "Song"
        val origin = fileSize(uri)?.let { "file:$name:$it" } ?: ""
        findOrigin(origin)?.let { throw AlreadyHave(it) }
        val ext = name.substringAfterLast('.', "").lowercase().takeIf { it.length in 2..5 } ?: "audio"
        val id = UUID.randomUUID().toString().take(12)
        val target = File(dir, "$id.$ext")
        try {
            ctx.contentResolver.openInputStream(uri).use { input ->
                input ?: throw ImportError("Couldn't open that file.")
                target.outputStream().use { input.copyTo(it) }
            }
        } catch (e: ImportError) {
            target.delete(); throw e
        } catch (e: Exception) {
            android.util.Log.w("Toneshop", "import copy failed: $uri", e)
            target.delete(); throw ImportError("Couldn't read that file.")
        }
        return addFile(target, id, name.substringBeforeLast('.'), source, origin = origin)
    }

    private fun fileSize(uri: Uri): Long? = try {
        ctx.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else null
        }
    } catch (_: Exception) { null }

    /** Adds a file that is already inside [dir]. Used by import and by the debug self-test. */
    fun addFile(target: File, id: String, fallbackTitle: String, source: String, useFileTitle: Boolean = true, origin: String = ""): Song {
        var duration = 0L
        var title: String? = null
        try {
            MediaMetadataRetriever().use { r ->
                r.setDataSource(target.path)
                val hasAudio = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO)
                duration = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                title = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)?.trim()?.takeIf { it.isNotEmpty() }
                if (hasAudio == null && duration == 0L) duration = 0L
                // Cover picture inside the song file, if it has one (a link's thumbnail may already be saved)
                if (!File(dir, "$id.jpg").exists()) r.embeddedPicture?.let { b ->
                    android.graphics.BitmapFactory.decodeByteArray(b, 0, b.size)?.let { saveArt(id, it) }
                }
            }
        } catch (e: Exception) {
            android.util.Log.w("Toneshop", "metadata failed: ${target.name} (${target.length()} bytes)", e)
        }
        if (duration <= 0L) {
            target.delete()
            throw ImportError("That file has no sound Toneshop can use. Try a song file (MP3, M4A, WAV…) or a video.")
        }
        val song = Song(id, (if (useFileTitle) title else null) ?: fallbackTitle, source, duration, target.name, System.currentTimeMillis(), origin)
        songs = listOf(song) + songs
        save()
        return song
    }

    private fun displayName(uri: Uri): String? = try {
        ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        } ?: uri.lastPathSegment
    } catch (_: Exception) { uri.lastPathSegment }

    private fun load(): List<Song> = try {
        val arr = JSONArray(index.readText())
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            Song(o.getString("id"), o.getString("title"), o.optString("source", "phone"),
                o.getLong("durationMs"), o.getString("fileName"), o.optLong("added"), o.optString("origin"))
        }.filter { File(dir, it.fileName).exists() }
    } catch (_: Exception) { emptyList() }

    private fun save() {
        val arr = JSONArray()
        songs.forEach {
            arr.put(JSONObject().put("id", it.id).put("title", it.title).put("source", it.source)
                .put("durationMs", it.durationMs).put("fileName", it.fileName).put("added", it.added).put("origin", it.origin))
        }
        val tmp = File(dir, "index.json.tmp")
        tmp.writeText(arr.toString())
        tmp.renameTo(index)
    }
}

/** Turns a thumbnail into a clean square tile picture. */
object Art {
    fun square(src: android.graphics.Bitmap): android.graphics.Bitmap? {
        if (src.width < 8 || src.height < 8) return null
        val b = src.copy(android.graphics.Bitmap.Config.ARGB_8888, false) ?: return null
        // Old YouTube thumbnails are 4:3 with black bars above and below the 16:9 picture: cut those off first.
        fun lum(c: Int) = ((c shr 16 and 255) * 3 + (c shr 8 and 255) * 6 + (c and 255)) / 10
        fun darkRow(y: Int) = (0 until b.width step maxOf(1, b.width / 48)).all { lum(b.getPixel(it, y)) < 24 }
        fun darkCol(x: Int) = (0 until b.height step maxOf(1, b.height / 48)).all { lum(b.getPixel(x, it)) < 24 }
        var top = 0; while (top < b.height / 3 && darkRow(top)) top++
        var bot = b.height - 1; while (bot > b.height * 2 / 3 && darkRow(bot)) bot--
        var left = 0; while (left < b.width / 3 && darkCol(left)) left++
        var right = b.width - 1; while (right > b.width * 2 / 3 && darkCol(right)) right--
        val w = right - left + 1; val h = bot - top + 1
        val side = minOf(w, h)
        val sq = android.graphics.Bitmap.createBitmap(b, left + (w - side) / 2, top + (h - side) / 2, side, side)
        return android.graphics.Bitmap.createScaledBitmap(sq, 256, 256, true)
    }
}

class ImportError(message: String) : Exception(message)

/** The song is already in the list: open that one instead of adding a copy. */
class AlreadyHave(val song: Song) : Exception("You already have this song.")

fun formatTime(ms: Long): String {
    val s = ms / 1000
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

fun sourceLabel(source: String) = when (source) {
    "youtube" -> "from YouTube"
    "spotify" -> "from a Spotify link"
    "apple" -> "from an Apple Music link"
    "soundcloud" -> "from SoundCloud"
    "bandcamp" -> "from Bandcamp"
    else -> "from your phone"
}
