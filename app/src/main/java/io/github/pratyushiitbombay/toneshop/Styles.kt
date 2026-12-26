package io.github.pratyushiitbombay.toneshop

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** A sound the user saved under a name ("Mine" tab on Shape the sound). */
data class Style(val name: String, val sound: Sound)

/** Saved styles in files/styles.json, newest first. */
class MyStyles(ctx: Context) {
    private val file = File(ctx.filesDir, "styles.json")

    fun all(): List<Style> = runCatching {
        val a = JSONArray(file.readText())
        (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            Style(o.getString("name"), soundFrom(o).copy(mine = ""))
        }
    }.getOrDefault(emptyList())

    /** Saves [sound] as [name]; a style with the same name is replaced. Returns the new list. */
    fun save(name: String, sound: Sound): List<Style> = write(listOf(Style(name, sound.copy(mine = ""))) + all().filter { !it.name.equals(name, true) })

    fun delete(name: String): List<Style> = write(all().filter { it.name != name })

    private fun write(list: List<Style>): List<Style> {
        val a = JSONArray()
        list.forEach { st ->
            a.put(soundJson(st.sound.copy(mine = "")).put("name", st.name))
        }
        val tmp = File(file.path + ".tmp"); tmp.writeText(a.toString()); tmp.renameTo(file)
        return list
    }
}

/** A sound as JSON (saved styles, and the screen's state if Android closes the app in the background). */
fun soundJson(s: Sound): JSONObject {
    val e = s.extras
    return JSONObject().put("vibe", s.vibe).put("amount", s.amount).put("mine", s.mine)
        .put("tone", e.tone.toDouble()).put("punch", e.punch.toDouble()).put("space", e.space.toDouble()).put("width", e.width.toDouble())
        .put("room", e.room).put("move", e.move).put("device", e.device).put("start", e.start).put("end", e.end)
        .put("mixSong", e.mixSong).put("mixFromMs", e.mixFromMs).put("mixAtMs", e.mixAtMs).put("mixDb", e.mixDb.toDouble())
}

fun soundFrom(o: JSONObject): Sound {
    fun Double.f() = if (isNaN()) 0f else toFloat()
    return Sound(
        o.optString("vibe"), o.optInt("amount", 100),
        Extras(o.optDouble("tone").f(), o.optDouble("punch").f(), o.optDouble("space").f(), o.optDouble("width").f(),
            o.optString("room"), o.optString("move"), o.optString("device"), o.optString("start"), o.optString("end"),
            o.optString("mixSong"), o.optLong("mixFromMs"), o.optLong("mixAtMs"), o.optDouble("mixDb", -6.0).toFloat()),
        o.optString("mine"),
    )
}
