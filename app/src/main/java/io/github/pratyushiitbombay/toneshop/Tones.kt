package io.github.pratyushiitbombay.toneshop

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.media.RingtoneManager
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.provider.Settings
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import android.provider.ContactsContract.Contacts as PC

/** Where a saved tone goes and what it becomes. */
enum class Use(
    val title: String, val sub: String, val button: String, val suffix: String,
    val folder: String, val ringtoneType: Int?, val maxMs: Long?,
) {
    Ringtone("Ringtone", "For all calls", "Save and set as ringtone", "ringtone",
        Environment.DIRECTORY_RINGTONES, RingtoneManager.TYPE_RINGTONE, null),
    Contact("Ringtone for one contact", "Pick who after saving", "Save and pick a contact", "ringtone",
        Environment.DIRECTORY_RINGTONES, null, null),
    Notification("Notification sound", "Apps that use the default · first 5 s", "Save and set for notifications", "notification",
        Environment.DIRECTORY_NOTIFICATIONS, RingtoneManager.TYPE_NOTIFICATION, 5_000),
    Alarm("Alarm", "Sets the default alarm sound", "Save and set as alarm", "alarm",
        Environment.DIRECTORY_ALARMS, RingtoneManager.TYPE_ALARM, null),
    Music("Just save it", "As a music file in Music › Toneshop", "Save", "",
        Environment.DIRECTORY_MUSIC, null, null),
}

/** Short words for the My tones list. */
val Use.short get() = when (this) { Use.Ringtone, Use.Contact -> "ringtone"; Use.Notification -> "notification sound"; Use.Alarm -> "alarm"; Use.Music -> "music" }
val Use.saved get() = when (this) { Use.Music -> "In Music"; else -> "Not in use" }

/** Result of a save, for the Done screen (and its Undo). */
data class Saved(val uri: Uri, val name: String, val use: Use, val previous: Uri?, val isSet: Boolean = true)

/** A contact's own ringtone (stored in the phone's contacts as CUSTOM_RINGTONE). Needs the contacts permission. */
object ContactTones {
    val perms = arrayOf(android.Manifest.permission.READ_CONTACTS, android.Manifest.permission.WRITE_CONTACTS)
    fun allowed(ctx: Context) = perms.all { ctx.checkSelfPermission(it) == android.content.pm.PackageManager.PERMISSION_GRANTED }

    /** Name and current own ringtone (null = uses the normal ringtone) of a picked contact. */
    fun info(ctx: Context, contact: Uri): Pair<String, String?>? = runCatching {
        ctx.contentResolver.query(contact, arrayOf(android.provider.ContactsContract.Contacts.DISPLAY_NAME,
            android.provider.ContactsContract.Contacts.CUSTOM_RINGTONE), null, null, null)?.use { c ->
            if (c.moveToFirst()) (c.getString(0) ?: "This contact") to c.getString(1) else null
        }
    }.getOrNull()

    fun set(ctx: Context, contact: Uri, tone: String?) {
        val v = ContentValues().apply { put(android.provider.ContactsContract.Contacts.CUSTOM_RINGTONE, tone) }
        if (ctx.contentResolver.update(contact, v, null, null) < 1) throw Exporter.ExportError("Couldn't change that contact's ringtone.")
    }

    /** Contacts whose own ringtone is this tone. */
    fun using(ctx: Context, tone: Uri): List<Pair<Uri, String>> {
        if (!allowed(ctx)) return emptyList()
        val id = runCatching { ContentUris.parseId(tone) }.getOrNull() ?: return emptyList()
        return runCatching {
            ctx.contentResolver.query(PC.CONTENT_URI, arrayOf(PC._ID, PC.DISPLAY_NAME, PC.CUSTOM_RINGTONE),
                "${PC.CUSTOM_RINGTONE} LIKE ?", arrayOf("%/audio/media/$id%"), null)?.use { c ->
                buildList {
                    while (c.moveToNext()) {
                        // LIKE also matches /123 inside /1234: check the id exactly
                        val rt = c.getString(2) ?: continue
                        if (runCatching { ContentUris.parseId(Uri.parse(rt.substringBefore('?'))) }.getOrNull() != id) continue
                        add(ContentUris.withAppendedId(PC.CONTENT_URI, c.getLong(0)) to (c.getString(1) ?: "A contact"))
                    }
                }
            } ?: emptyList()
        }.getOrDefault(emptyList())
    }
}

/** "Mom" → "Mom's", "James" → "James's" (simple, reads fine in both). */
fun possessive(name: String) = "$name's"


object Tones {
    /** Changing the phone's ringtone needs "Modify system settings", which Android asks for in its own screen. */
    fun canSet(ctx: Context) = Settings.System.canWrite(ctx)

    /** Puts [file] into the phone's shared sound folders (Ringtones/Toneshop, …) so every app can see and play it. */
    fun publish(ctx: Context, file: File, name: String, use: Use): Uri {
        val r = ctx.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Audio.Media.DISPLAY_NAME, "$name.m4a")
            put(MediaStore.Audio.Media.TITLE, name)
            put(MediaStore.Audio.Media.MIME_TYPE, "audio/mp4")
            put(MediaStore.Audio.Media.RELATIVE_PATH, use.folder + "/Toneshop")
            put(MediaStore.Audio.Media.IS_RINGTONE, use == Use.Ringtone || use == Use.Contact)
            put(MediaStore.Audio.Media.IS_NOTIFICATION, use == Use.Notification)
            put(MediaStore.Audio.Media.IS_ALARM, use == Use.Alarm)
            put(MediaStore.Audio.Media.IS_MUSIC, use == Use.Music)
            put(MediaStore.Audio.Media.IS_PENDING, 1)
        }
        val uri = r.insert(MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values)
            ?: throw Exporter.ExportError("Couldn't save to the phone's sound folder.")
        try {
            r.openOutputStream(uri)!!.use { out -> file.inputStream().use { it.copyTo(out) } }
            r.update(uri, ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) {
            r.delete(uri, null, null)
            throw Exporter.ExportError("Couldn't save to the phone's sound folder.")
        }
        return uri
    }

    fun current(ctx: Context, use: Use): Uri? =
        use.ringtoneType?.let { RingtoneManager.getActualDefaultRingtoneUri(ctx, it) }

    fun set(ctx: Context, use: Use, uri: Uri?) {
        use.ringtoneType?.let { RingtoneManager.setActualDefaultRingtoneUri(ctx, it, uri) }
    }

    /** Full pipeline used by the Save button and the self-test. Runs off the main thread. */
    /** [setIt] = false: saved in the right sound folder (so Android's own list shows it) but not set as the default. */
    fun save(ctx: Context, lib: Library, song: Song, part: Part, sound: Sound, name: String, use: Use, setIt: Boolean = true): Saved {
        val tmp = File.createTempFile("export", ".m4a", ctx.cacheDir)
        try {
            val layer = sound.extras.mixSong.takeIf { it.isNotEmpty() }?.let { lib.find(it) }?.let { lib.file(it) }
            val ms = Exporter.export(lib.file(song), tmp, part, sound, use.maxMs, layer)
            val uri = publish(ctx, tmp, name, use)
            // Android adds " (1)" when the name is taken: show the real one.
            val real = runCatching {
                ctx.contentResolver.query(uri, arrayOf(MediaStore.Audio.Media.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) c.getString(0)?.substringBeforeLast('.') else null
                }
            }.getOrNull() ?: name
            val prev = current(ctx, use)
            val isSet = setIt && use.ringtoneType != null
            if (isSet) set(ctx, use, uri)
            MyTones(ctx).add(Tone(uri.toString(), real, use, song.title, ms, sound.label, System.currentTimeMillis(), prev?.toString()))
            return Saved(uri, real, use, prev, isSet)
        } finally {
            tmp.delete()
        }
    }

    fun suggestedName(song: Song, use: Use) =
        if (use.suffix.isEmpty()) song.title else "${song.title} (${use.suffix})"
}

/** A tone the user made, for the My tones list. [previous] = the sound it replaced (to put back if it's deleted while in use). */
data class Tone(val uri: String, val name: String, val use: Use, val song: String, val ms: Long, val vibe: String,
                val created: Long, val previous: String?) {
    val id get() = runCatching { ContentUris.parseId(Uri.parse(uri)) }.getOrDefault(-1)
}

/** Saved tones in files/tones.json, newest first. The files themselves live in the phone's shared sound folders. */
class MyTones(private val ctx: Context) {
    private val file = File(ctx.filesDir, "tones.json")

    fun load(): List<Tone> = runCatching {
        val arr = JSONArray(file.readText())
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            Tone(o.getString("uri"), o.getString("name"), Use.valueOf(o.getString("use")), o.optString("song"),
                o.optLong("ms"), o.optString("vibe"), o.optLong("created"), o.optString("previous").ifEmpty { null })
        }
    }.getOrDefault(emptyList())

    private fun write(list: List<Tone>) {
        val arr = JSONArray()
        list.forEach {
            arr.put(JSONObject().put("uri", it.uri).put("name", it.name).put("use", it.use.name).put("song", it.song)
                .put("ms", it.ms).put("vibe", it.vibe).put("created", it.created).put("previous", it.previous ?: ""))
        }
        val tmp = File(ctx.filesDir, "tones.json.tmp")
        tmp.writeText(arr.toString())
        tmp.renameTo(file)
    }

    @Synchronized fun add(t: Tone) = write(listOf(t) + load())

    /** Tones whose file still exists (the user may have deleted some in a file manager). Drops the rest. */
    fun alive(): List<Tone> {
        val all = load()
        val ok = all.filter { t ->
            runCatching { ctx.contentResolver.query(Uri.parse(t.uri), arrayOf(MediaStore.Audio.Media._ID), null, null, null)?.use { it.count > 0 } == true }
                .getOrDefault(false)
        }
        if (ok.size != all.size) {
            write(ok)
            // Deleted in a file manager while in use: put back the sound it replaced, not Android's random fallback
            (all - ok.toSet()).forEach { t -> runCatching { putBack(t, inUse(t)) } }
        }
        return ok
    }

    /** What this tone is set as right now: Ringtone, Notification, Alarm (can be several), or none. */
    fun inUse(t: Tone): List<Use> = listOf(Use.Ringtone, Use.Notification, Use.Alarm).filter { u ->
        Tones.current(ctx, u)?.let { cur -> runCatching { ContentUris.parseId(cur) }.getOrNull() == t.id } == true
    }

    /** What a tone was doing before Delete, so Undo can put it back. */
    data class Retired(val tone: Tone, val uses: List<Use>, val contacts: List<Uri>)

    /** Step 1 of Delete (Undo still possible): the phone stops using it. If it was in use, the sound it replaced
     *  (or the phone's first built-in one) comes back; contacts go back to the normal ringtone. The file stays. */
    fun retire(t: Tone): Retired {
        val contacts = ContactTones.using(ctx, Uri.parse(t.uri)).map { it.first }
        contacts.forEach { c -> runCatching { ContactTones.set(ctx, c, null) } }
        val uses = inUse(t)
        putBack(t, uses)
        return Retired(t, uses, contacts)
    }

    /** Undo: the tone is used again wherever it was. */
    fun unretire(r: Retired) {
        android.util.Log.i("Toneshop", "undo delete ${r.tone.name} uses=${r.uses} contacts=${r.contacts}")
        r.uses.forEach { u -> runCatching { Tones.set(ctx, u, Uri.parse(r.tone.uri)) } }
        r.contacts.forEach { c -> runCatching { ContactTones.set(ctx, c, r.tone.uri) }.onFailure { android.util.Log.w("Toneshop", "undo contact", it) } }
    }

    /** Deletes right away (retire + remove the file). */
    fun delete(t: Tone) { retire(t); remove(t) }

    /** Step 2 of Delete, when Undo has run out: the file and the entry go. */
    fun remove(t: Tone) {
        android.util.Log.i("Toneshop", "remove tone ${t.name}")
        runCatching { ctx.contentResolver.delete(Uri.parse(t.uri), null, null) }
            .onFailure { android.util.Log.w("Toneshop", "delete tone", it) }
        synchronized(this) { write(load().filter { it.uri != t.uri }) }
    }

    /** New name for a tone: the file in the phone's sound folder and its title change; where it's in use stays the same
     *  (the phone keeps it by its id). Returns the name Android actually gave it (it adds " (1)" if the name is taken). */
    fun rename(t: Tone, newName: String): String {
        val uri = Uri.parse(t.uri)
        val v = ContentValues().apply { put(MediaStore.Audio.Media.DISPLAY_NAME, "$newName.m4a") }
        if (ctx.contentResolver.update(uri, v, null, null) < 1) throw Exporter.ExportError("Couldn't rename that tone.")
        // The title (what Android's sound settings show) separately: the file move above re-reads the old one
        runCatching {
            val r = ctx.contentResolver
            r.update(uri, ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 1) }, null, null)
            val n = r.update(uri, ContentValues().apply { put(MediaStore.Audio.Media.TITLE, newName) }, null, null)
            r.update(uri, ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) }, null, null)
            android.util.Log.i("Toneshop", "rename title rows=$n")
        }.onFailure { android.util.Log.w("Toneshop", "rename title", it) }
        val real = runCatching {
            ctx.contentResolver.query(uri, arrayOf(MediaStore.Audio.Media.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0)?.substringBeforeLast('.') else null
            }
        }.getOrNull() ?: newName
        synchronized(this) { write(load().map { if (it.uri == t.uri) it.copy(name = real) else it }) }
        return real
    }

    private fun putBack(t: Tone, uses: List<Use>) = uses.forEach { u ->
        val back = t.previous?.let { Uri.parse(it) }?.takeIf { p -> runCatching { ContentUris.parseId(p) }.getOrNull() != t.id && exists(p) }
            ?: firstBuiltIn(u)
        runCatching { Tones.set(ctx, u, back) }
    }

    private fun exists(u: Uri) = runCatching { ctx.contentResolver.query(u, null, null, null, null)?.use { it.count > 0 } == true }.getOrDefault(false)

    private fun firstBuiltIn(u: Use): Uri? = runCatching {
        val rm = RingtoneManager(ctx).apply { setType(u.ringtoneType!!) }
        val c = rm.cursor
        var found: Uri? = null
        while (found == null && c.moveToNext()) {
            val uri = rm.getRingtoneUri(c.position)
            if (uri.toString().contains("/internal/")) found = uri   // the phone's own sounds, not files people added
        }
        found
    }.getOrNull()
}
