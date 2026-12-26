package io.github.pratyushiitbombay.toneshop

import android.app.Activity
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * New Toneshop versions (1.4+). Toneshop isn't on the Play Store, so it updates itself:
 * once a day it asks GitHub for the newest release of the public toneshop-android repo (one small request),
 * and if there's a newer one the Home screen offers Update / Later. Update downloads Toneshop.apk from that release
 * and hands it to Android's installer. Android itself refuses an APK signed with another key, and Toneshop checks
 * the name, version and key first too (so a wrong file gets a clear message instead of Android's "App not installed").
 */
object Updates {
    const val FEED = "https://api.github.com/repos/pratyushiitbombay/toneshop-android/releases/latest"
    const val PAGE = "https://toneshop.pratyush-iitb.com/#android"
    const val ACTION_STATUS = "io.github.pratyushiitbombay.toneshop.UPDATE_STATUS"
    private const val DAY = 20 * 3600 * 1000L

    data class Info(val version: String, val notes: String, val apk: String, val size: Long)

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("updates", Context.MODE_PRIVATE)

    /** "1.10" > "1.9"; a leading "v" is ignored. */
    fun isNewer(a: String, than: String): Boolean {
        fun p(s: String) = s.trim().trimStart('v', 'V').split('.').map { it.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }
        val x = p(a); val y = p(than)
        for (i in 0 until maxOf(x.size, y.size)) {
            val u = x.getOrElse(i) { 0 }; val v = y.getOrElse(i) { 0 }
            if (u != v) return u > v
        }
        return false
    }

    /** Debug builds only: a test feed (the emulator's own little server) instead of GitHub. */
    fun setTestFeed(ctx: Context, url: String?) { prefs(ctx).edit().putString("feed", url).putLong("checked", 0).apply() }
    private fun feed(ctx: Context) = if (BuildConfig.DEBUG) prefs(ctx).getString("feed", null) ?: FEED else FEED

    private fun cached(ctx: Context): Info? = prefs(ctx).getString("info", null)?.let { t ->
        runCatching { JSONObject(t).let { Info(it.getString("version"), it.optString("notes"), it.getString("apk"), it.optLong("size")) } }.getOrNull()
    }

    /**
     * The newer version, or null if this is the newest. Asks GitHub at most once a day unless [force].
     * Throws only when [force] and GitHub couldn't be reached ("Check for updates" says so).
     */
    fun check(ctx: Context, force: Boolean): Info? {
        val p = prefs(ctx)
        val due = force || System.currentTimeMillis() - p.getLong("checked", 0) > DAY
        if (due) {
            val fresh = runCatching { fetch(feed(ctx)) }
            fresh.onSuccess { info ->
                p.edit().putLong("checked", System.currentTimeMillis())
                    .putString("info", info?.let { JSONObject().put("version", it.version).put("notes", it.notes).put("apk", it.apk).put("size", it.size).toString() })
                    .apply()
            }.onFailure { if (force) throw Exception("Toneshop couldn't check for a new version. Check your internet connection and try again.") }
        }
        return cached(ctx)?.takeIf { isNewer(it.version, BuildConfig.VERSION_NAME) }
    }

    /** null = no release yet (or no Toneshop.apk in it). */
    private fun fetch(url: String): Info? {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 10_000; c.readTimeout = 10_000
        c.setRequestProperty("Accept", "application/vnd.github+json")
        c.setRequestProperty("User-Agent", "Toneshop-Android/${BuildConfig.VERSION_NAME}")
        try {
            if (c.responseCode == 404) return null
            if (c.responseCode != 200) throw Exception("HTTP ${c.responseCode}")
            val j = JSONObject(c.inputStream.bufferedReader().readText())
            if (j.optBoolean("draft") || j.optBoolean("prerelease")) return null
            val assets = j.optJSONArray("assets") ?: return null
            for (i in 0 until assets.length()) {
                val a = assets.getJSONObject(i)
                if (a.optString("name") == "Toneshop.apk")
                    return Info(j.getString("tag_name").trim().trimStart('v', 'V'), plainNotes(j.optString("body")),
                        a.getString("browser_download_url"), a.optLong("size"))
            }
            return null
        } finally { c.disconnect() }
    }

    /** Release notes as a few plain lines (no Markdown marks, no "What's new" heading). */
    fun plainNotes(md: String) = md.lines().map {
        it.replace(Regex("^#+\\s*"), "").replace(Regex("^\\s*[-*]\\s+"), "• ").replace("**", "").replace("`", "").trim()
    }.filter { it.isNotEmpty() && !Regex("^what'?s new:?$", RegexOption.IGNORE_CASE).matches(it) }.take(5).joinToString("\n")

    /** "Later": that version isn't offered again for a week (a newer one is). */
    fun snooze(ctx: Context, version: String) { prefs(ctx).edit().putString("later", version).putLong("laterAt", System.currentTimeMillis()).apply() }
    fun snoozed(ctx: Context, version: String): Boolean {
        val p = prefs(ctx)
        return p.getString("later", null) == version && System.currentTimeMillis() - p.getLong("laterAt", 0) < 7 * 24 * 3600 * 1000L
    }

    /** The version just installed over an older one ("Updated to 1.5", said once), else null. Clears the downloaded APK. */
    fun justUpdated(ctx: Context): String? {
        val p = prefs(ctx); val was = p.getString("ran", null); val now = BuildConfig.VERSION_NAME
        if (was == now) return null
        p.edit().putString("ran", now).apply()
        File(ctx.cacheDir, "updates").listFiles()?.forEach { it.delete() }
        return now.takeIf { was != null && isNewer(now, was) }
    }

    private fun apkFile(ctx: Context, info: Info) = File(File(ctx.cacheDir, "updates").apply { mkdirs() }, "Toneshop-${info.version}.apk")

    /** The new version's APK, already downloaded and checked (e.g. Android restarted Toneshop on the permission page). */
    fun ready(ctx: Context, info: Info): File? = apkFile(ctx, info).takeIf { it.exists() && runCatching { verify(ctx, it) }.isSuccess }

    /** Downloads the APK (progress 0–100) and checks it. Old downloads are deleted. */
    fun download(ctx: Context, info: Info, progress: (Int) -> Unit, cancelled: () -> Boolean): File {
        ready(ctx, info)?.let { return it }
        val dir = File(ctx.cacheDir, "updates")
        dir.listFiles()?.forEach { it.delete() }
        val part = File(dir, "download.part")
        var url = URL(info.apk)
        var c: HttpURLConnection
        var hops = 0
        while (true) {   // GitHub sends release files on to its download server
            c = url.openConnection() as HttpURLConnection
            c.connectTimeout = 15_000; c.readTimeout = 30_000; c.instanceFollowRedirects = false
            c.setRequestProperty("User-Agent", "Toneshop-Android/${BuildConfig.VERSION_NAME}")
            if (c.responseCode in 300..399 && hops++ < 5) { url = URL(url, c.getHeaderField("Location")); c.disconnect(); continue }
            break
        }
        try {
            if (c.responseCode != 200) throw Exception("The download didn't start (HTTP ${c.responseCode}). Try again in a minute.")
            val total = c.contentLengthLong.takeIf { it > 0 } ?: info.size
            var got = 0L
            c.inputStream.use { inp ->
                part.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        if (cancelled()) throw Cancelled()
                        val n = inp.read(buf); if (n < 0) break
                        out.write(buf, 0, n); got += n
                        if (total > 0) progress((got * 100 / total).toInt().coerceIn(0, 100))
                    }
                }
            }
            if (info.size > 0 && got != info.size) throw Exception("The download was cut off. Try again.")
        } catch (e: Exception) { part.delete(); throw e } finally { c.disconnect() }
        val f = apkFile(ctx, info)
        part.renameTo(f)
        try { verify(ctx, f) } catch (e: Exception) { f.delete(); throw e }
        return f
    }

    class Cancelled : Exception("Stopped.")

    /** Same app, newer, signed with the same key as this one. */
    fun verify(ctx: Context, f: File) {
        val pm = ctx.packageManager
        val flags = PackageManager.GET_SIGNING_CERTIFICATES
        val new = pm.getPackageArchiveInfo(f.path, flags) ?: throw Exception("That download isn't a working Toneshop. Try again.")
        val mine = pm.getPackageInfo(ctx.packageName, flags)
        if (new.packageName != ctx.packageName) throw Exception("That download isn't Toneshop.")
        if (new.longVersionCode <= mine.longVersionCode) throw Exception("You already have this version.")
        var a = new.signingInfo?.apkContentsSigners?.map { it.toCharsString() }?.toSet()
        var b = mine.signingInfo?.apkContentsSigners?.map { it.toCharsString() }?.toSet()
        if (a.isNullOrEmpty()) {   // Android 10–12 don't read the key of a file that isn't installed the new way: ask the old way
            @Suppress("DEPRECATION") val old = PackageManager.GET_SIGNATURES
            @Suppress("DEPRECATION") a = pm.getPackageArchiveInfo(f.path, old)?.signatures?.map { it.toCharsString() }?.toSet()
            @Suppress("DEPRECATION") b = pm.getPackageInfo(ctx.packageName, old).signatures?.map { it.toCharsString() }?.toSet()
        }
        if (a.isNullOrEmpty() || a != b) throw Exception("That download isn't signed by Toneshop, so it wasn't installed.")
    }

    /** Android asks once: "Allow from this source" for Toneshop. */
    fun canInstall(ctx: Context) = ctx.packageManager.canRequestPackageInstalls()
    fun permissionIntent(ctx: Context) = Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
        android.net.Uri.parse("package:${ctx.packageName}"))

    /** Hands the APK to Android's installer. The answer comes back to MainActivity as [ACTION_STATUS]. */
    fun install(a: Activity, f: File) {
        val pi = a.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(a.packageName)
            setSize(f.length())
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = pi.createSession(params)
        pi.openSession(id).use { s ->
            s.openWrite("Toneshop.apk", 0, f.length()).use { out -> f.inputStream().use { it.copyTo(out) }; s.fsync(out) }
            val back = Intent(a, MainActivity::class.java).setAction(ACTION_STATUS)
            val p = PendingIntent.getActivity(a, id, back, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)
            s.commit(p.intentSender)
        }
    }
}

/** What the update card on Home shows. */
sealed class UpdState {
    data object None : UpdState()
    data class Available(val info: Updates.Info, val error: String? = null) : UpdState()
    data class Downloading(val info: Updates.Info, val pct: Int) : UpdState()
    data class NeedsPermission(val info: Updates.Info) : UpdState()
    data class Installing(val info: Updates.Info) : UpdState()
}
