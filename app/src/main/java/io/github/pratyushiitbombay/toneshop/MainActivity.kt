package io.github.pratyushiitbombay.toneshop

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

class MainActivity : ComponentActivity() {
    private lateinit var lib: Library
    /** A song shared into the app (Share › Toneshop) waits here until the screen picks it up. */
    private val incoming = mutableStateOf<Uri?>(null)
    /** A link shared into the app (YouTube app › Share › Toneshop). */
    private val incomingLink = mutableStateOf<String?>(null)
    private val selftest = mutableStateOf<String?>(null)
    /** Android's installer answering about an update (needs a tap to confirm / done / failed). */
    private val installStatus = mutableStateOf<Intent?>(null)
    /** Counts every return to the app (e.g. back from Android's "Allow from this source" page). */
    private val resumes = mutableIntStateOf(0)
    /** Debug: `updfeed:<url>` asks the test feed now. */
    private val testCheck = mutableIntStateOf(0)

    override fun onResume() { super.onResume(); resumes.intValue++ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lib = Library(this)
        // Only a fresh start handles the Share: a rebuilt screen (or a reopen from Recents) must not run it again
        val fromHistory = intent?.flags?.and(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0
        if (savedInstanceState == null && !fromHistory) handle(intent)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = C.accent, background = C.bg, surface = C.bg)) {
                App()
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(i: Intent?) {
        if (i?.action == Updates.ACTION_STATUS) { installStatus.value = i; return }
        if (i?.action == Intent.ACTION_SEND) {
            val uri = if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                      else @Suppress("DEPRECATION") i.getParcelableExtra(Intent.EXTRA_STREAM)
            if (uri != null) incoming.value = uri
            else i.getStringExtra(Intent.EXTRA_TEXT)?.let { t -> incomingLink.value = Links.findUrl(t) ?: t }
        }
        // Debug builds only: `adb shell am start … --es selftest import:<file in the app's external files folder>`
        if (BuildConfig.DEBUG) i?.getStringExtra("selftest")?.let { selftest.value = it }
    }

    @Composable
    private fun App() {
        var songs by remember { mutableStateOf(lib.songs) }
        var openId by rememberSaveable { mutableStateOf<String?>(null) }
        // Saveable: if Android closes Toneshop in the background (e.g. on the "Modify system settings" page), you come back to the same step
        var part by rememberSaveable(stateSaver = PartSaver) { mutableStateOf<Part?>(null) }
        var sound by rememberSaveable(stateSaver = SoundSaver) { mutableStateOf(Sound()) }
        var shaping by rememberSaveable { mutableStateOf(false) }    // on the Shape the sound step
        var saving by rememberSaveable { mutableStateOf(false) }     // on the Save step
        var saved by rememberSaveable(stateSaver = SavedSaver) { mutableStateOf<Saved?>(null) }
        fun openSong(id: String?) { openId = id; part = null; sound = Sound(); shaping = false; saving = false; saved = null }
        var tab by rememberSaveable { mutableStateOf("home") }
        var busy by remember { mutableStateOf(false) }
        val scope = rememberCoroutineScope()
        var removed by remember { mutableStateOf<Song?>(null) }
        LaunchedEffect(removed) {
            val r = removed ?: return@LaunchedEffect
            delay(6_000)
            withContext(Dispatchers.IO) { lib.purge(r) }   // no Undo: now really delete the file
            if (removed == r) removed = null
        }
        fun remove(s: Song) {
            removed?.let { old -> scope.launch(Dispatchers.IO) { lib.purge(old) } }
            lib.remove(s); songs = lib.songs; removed = s
        }

        fun import(uri: Uri) {
            busy = true
            scope.launch {
                val result = withContext(Dispatchers.IO) { runCatching { lib.importUri(uri) } }
                busy = false
                result.onSuccess { songs = lib.songs; openSong(it.id) }
                    .onFailure {
                        if (it is AlreadyHave) { toast("You already have this song."); openSong(it.song.id) }
                        else Toast.makeText(this@MainActivity, it.message ?: "Couldn't add that song.", Toast.LENGTH_LONG).show()
                    }
            }
        }

        // ---- links: classify → download / look up on YouTube / search
        var link by remember { mutableStateOf<LinkState>(LinkState.Idle) }
        var linkText by rememberSaveable { mutableStateOf("") }
        var linkJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
        val stopFlag = remember { java.util.concurrent.atomic.AtomicBoolean(false) }
        // Leaving the app for good stops a download instead of letting it finish unseen
        DisposableEffect(Unit) { onDispose { if (isFinishing) stopFlag.set(true) } }
        fun stopLink() { stopFlag.set(true); linkJob?.cancel(); link = LinkState.Idle }

        fun fetchUrl(url: String, source: String) {
            stopFlag.set(false)
            link = LinkState.Working(0, "Finding the audio…")
            DownloadService.start(this@MainActivity)
            linkJob = scope.launch {
                val r = try {
                    withContext(Dispatchers.IO) {
                        runCatching {
                            Links.fetch(url, lib, source, progress = { p, line ->
                                DownloadService.update(this@MainActivity, line, p)
                                scope.launch { if (link is LinkState.Working) link = LinkState.Working(p, line) }
                            }, cancelled = { stopFlag.get() })
                        }
                    }
                } finally { DownloadService.stop(this@MainActivity) }
                r.onSuccess { link = LinkState.Idle; linkText = ""; songs = lib.songs; openSong(it.id) }
                    .onFailure {
                        if (it is AlreadyHave) { link = LinkState.Idle; linkText = ""; toast("You already have this song."); openSong(it.song.id) }
                        else link = if (stopFlag.get()) LinkState.Idle else LinkState.Failed(it.message ?: "Couldn't get that song.")
                    }
            }
        }

        fun submitLink(text: String) {
            linkText = text.trim()
            when (val inp = Links.classify(text)) {
                Input.Empty -> {}
                is Input.Link -> fetchUrl(inp.url, when (Links.site(inp.url)) { "SoundCloud" -> "soundcloud"; "Bandcamp" -> "bandcamp"; else -> "youtube" })
                is Input.Unsupported -> link = LinkState.Failed("Toneshop can get songs from YouTube, SoundCloud, Spotify and Apple Music links. For ${Links.site(inp.url)}, save the video to your phone and pick it below.")
                is Input.Search, is Input.Music -> {
                    stopFlag.set(false)
                    val music = inp as? Input.Music
                    link = LinkState.Working(10, if (music != null) "Reading the link…" else "Searching YouTube…")
                    linkJob = scope.launch {
                        val r = withContext(Dispatchers.IO) {
                            runCatching {
                                val q = music?.let { Links.musicQuery(it.url) } ?: (inp as Input.Search).query
                                if (music != null) scope.launch { link = LinkState.Working(50, "Searching YouTube for \u201c$q\u201d…") }
                                q to Links.search(q)
                            }
                        }
                        if (stopFlag.get()) { link = LinkState.Idle; return@launch }
                        r.onSuccess { (q, hits) ->
                            val site = music?.let { Links.site(it.url) }
                            link = LinkState.Results(q, site?.let { "$it songs are copy-protected, so here are matches from YouTube" }, hits,
                                when (site) { "Spotify" -> "spotify"; "Apple Music" -> "apple"; else -> "youtube" })
                        }.onFailure { link = LinkState.Failed(it.message ?: "Couldn't search right now.") }
                    }
                }
            }
        }

        val sharedLink by incomingLink
        LaunchedEffect(sharedLink) { sharedLink?.let { incomingLink.value = null; openSong(null); tab = "home"; submitLink(it) } }

        val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let { import(it) } }

        val shared by incoming
        LaunchedEffect(shared) { shared?.let { incoming.value = null; tab = "home"; import(it) } }

        val test by selftest
        LaunchedEffect(test) { test?.let { cmd -> selftest.value = null; scope.launch { runSelftest(cmd) { s -> songs = lib.songs; openSong(s) } } } }

        // ---- new versions (Updates.kt): card on Home, Update → download → Android's installer
        var upd by remember { mutableStateOf<UpdState>(UpdState.None) }
        var checking by remember { mutableStateOf(false) }
        val updStop = remember { java.util.concurrent.atomic.AtomicBoolean(false) }
        LaunchedEffect(Unit) {
            Updates.justUpdated(this@MainActivity)?.let { toast("Toneshop is updated to $it.") }
            val info = withContext(Dispatchers.IO) { runCatching { Updates.check(this@MainActivity, false) }.getOrNull() }
            if (info != null && !Updates.snoozed(this@MainActivity, info.version) && upd == UpdState.None) upd = UpdState.Available(info)
        }
        fun startUpdate(info: Updates.Info) {
            updStop.set(false)
            upd = UpdState.Downloading(info, 0)
            scope.launch {
                val r = withContext(Dispatchers.IO) {
                    runCatching {
                        Updates.download(this@MainActivity, info, { p -> scope.launch { if (upd is UpdState.Downloading) upd = UpdState.Downloading(info, p) } },
                            { updStop.get() })
                    }
                }
                r.onSuccess { f ->
                    if (!Updates.canInstall(this@MainActivity)) { upd = UpdState.NeedsPermission(info); return@onSuccess }
                    upd = UpdState.Installing(info)
                    withContext(Dispatchers.IO) { runCatching { Updates.install(this@MainActivity, f) } }
                        .onFailure { upd = UpdState.Available(info, "Android didn't take the update: ${it.message}") }
                }.onFailure { upd = if (it is Updates.Cancelled) UpdState.Available(info) else UpdState.Available(info, it.message ?: "The download didn't finish. Try again.") }
                if (BuildConfig.DEBUG) Log.i("ToneshopTest", "upd state=${upd::class.simpleName}")
            }
        }
        fun checkNow(fromTest: Boolean = false) {
            checking = true
            scope.launch {
                val r = withContext(Dispatchers.IO) { runCatching { Updates.check(this@MainActivity, true) } }
                checking = false
                r.onSuccess { info ->
                    if (info != null) { if (upd !is UpdState.Downloading && upd !is UpdState.Installing) upd = UpdState.Available(info) }
                    else if (!fromTest) toast("You have the newest version (${BuildConfig.VERSION_NAME}).")
                    if (fromTest) Log.i("ToneshopTest", "PASS updcheck latest=${info?.version ?: "none"} notes=${info?.notes?.replace('\n', '|')}")
                }.onFailure {
                    if (fromTest) Log.i("ToneshopTest", "FAIL updcheck ${it.message}")
                    else Toast.makeText(this@MainActivity, it.message, Toast.LENGTH_LONG).show()
                }
            }
        }
        val tc by testCheck
        LaunchedEffect(tc) { if (tc > 0) checkNow(fromTest = true) }
        // Back from Android's "Allow from this source" page with it turned on: carry on by itself
        val resumed by resumes
        LaunchedEffect(resumed) {
            (upd as? UpdState.NeedsPermission)?.let { if (Updates.canInstall(this@MainActivity)) startUpdate(it.info) }
        }
        val status by installStatus
        LaunchedEffect(status) {
            val i = status ?: return@LaunchedEffect
            installStatus.value = null
            val info = when (val u = upd) { is UpdState.Installing -> u.info; is UpdState.Available -> u.info; else -> null }
            val st = i.getIntExtra(android.content.pm.PackageInstaller.EXTRA_STATUS, -999)
            if (BuildConfig.DEBUG) Log.i("ToneshopTest", "upd install status=$st ${i.getStringExtra(android.content.pm.PackageInstaller.EXTRA_STATUS_MESSAGE)}")
            when (st) {
                android.content.pm.PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                    val confirm = if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                                  else @Suppress("DEPRECATION") i.getParcelableExtra(Intent.EXTRA_INTENT)
                    confirm?.let { runCatching { startActivity(it) } }
                }
                android.content.pm.PackageInstaller.STATUS_SUCCESS -> upd = UpdState.None
                android.content.pm.PackageInstaller.STATUS_FAILURE_ABORTED -> info?.let { upd = UpdState.Available(it) }
                else -> info?.let { upd = UpdState.Available(it, "Android didn't install the update" +
                    (i.getStringExtra(android.content.pm.PackageInstaller.EXTRA_STATUS_MESSAGE)?.let { m -> " ($m)" } ?: "") + ". Try again.") }
            }
        }

        val open = openId?.let { lib.find(it) }
        // Home: Back stops a download / closes the results first; My tones goes back to Home
        BackHandler(enabled = open == null && (link is LinkState.Working || link is LinkState.Results)) {
            if (link is LinkState.Working) { stopLink(); toast("Stopped.") } else link = LinkState.Idle
        }
        BackHandler(enabled = open == null && tab == "tones") { tab = "home" }
        BackHandler(enabled = open != null) {
            when {
                saved != null -> openSong(null)
                saving -> saving = false
                shaping -> shaping = false
                else -> openSong(null)
            }
        }

        Column(Modifier.fillMaxSize().background(C.bg).statusBarsPadding().imePadding()) {
            Box(Modifier.weight(1f)) {
                val p = part
                val done = saved
                when {
                    open != null && done != null -> DoneScreen(done, onTones = { openSong(null); tab = "tones" }) { openSong(null) }
                    open != null && saving && p != null -> SaveScreen(open, lib, p, sound, onBack = { saving = false }, onSaved = { saved = it })
                    open != null && shaping && p != null -> SoundScreen(open, lib, p, sound, onSound = { sound = it },
                        onBack = { shaping = false }, onNext = { saving = true })
                    open != null -> PartScreen(open, lib, part, onPart = { part = it }, onBack = { openSong(null) }, onNext = { shaping = true })
                    tab == "tones" -> TonesScreen()
                    else -> HomeScreen(
                        songs = songs, busy = busy, link = link, text = linkText,
                        onText = { linkText = it; if (link is LinkState.Failed) link = LinkState.Idle },
                        onPickFile = { picker.launch(arrayOf("audio/*", "video/*")) },
                        onLink = { submitLink(it) },
                        onHit = { h, source -> fetchUrl(h.url, source) },
                        onStop = { stopLink() },
                        onCloseResults = { if (link !is LinkState.Working) link = LinkState.Idle },
                        onOpen = { openSong(it.id) },
                        onRemove = { remove(it) },
                        update = upd, checking = checking, onCheck = { checkNow() },
                        onUpdate = {
                            when (val u = upd) {
                                is UpdState.Available -> startUpdate(u.info)
                                is UpdState.NeedsPermission -> runCatching { startActivity(Updates.permissionIntent(this@MainActivity)) }
                                else -> {}
                            }
                        },
                        onLater = {
                            when (val u = upd) {
                                is UpdState.Downloading -> updStop.set(true)
                                is UpdState.Available -> { Updates.snooze(this@MainActivity, u.info.version); upd = UpdState.None }
                                is UpdState.NeedsPermission -> { Updates.snooze(this@MainActivity, u.info.version); upd = UpdState.None }
                                else -> {}
                            }
                        },
                    )
                }
            }
            removed?.takeIf { open == null && tab == "home" }?.let { r ->
                UndoBar("Removed ${r.title}") { lib.restore(r); songs = lib.songs; removed = null }
            }
            @OptIn(ExperimentalLayoutApi::class)
            val typing = WindowInsets.isImeVisible
            if (open == null && !typing) BottomNav(tab == "home", { tab = "home" }, { tab = "tones" })
        }
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

    /** Debug-only test hooks, results in logcat under tag "ToneshopTest". */
    private suspend fun runSelftest(cmd: String, show: (String?) -> Unit) {
        val log = { m: String -> Log.i("ToneshopTest", m); Unit }
        val (kind, arg) = cmd.substringBefore(':') to cmd.substringAfter(':', "")
        when (kind) {
            "import" -> {
                val src = File(getExternalFilesDir(null), arg)
                val r = withContext(Dispatchers.IO) {
                    runCatching {
                        val id = UUID.randomUUID().toString().take(12)
                        val target = File(lib.dir, "$id.${src.extension.ifEmpty { "audio" }}")
                        src.copyTo(target, overwrite = true)
                        lib.addFile(target, id, src.nameWithoutExtension, "phone")
                    }
                }
                r.onSuccess { log("PASS import ${it.title} ${it.durationMs}ms"); show(it.id) }
                    .onFailure { log("FAIL import ${it.message}") }
            }
            "open" -> { val s = lib.songs.getOrNull(arg.toIntOrNull() ?: 0); log(if (s != null) "PASS open ${s.title}" else "FAIL open"); show(s?.id) }
            "home" -> { show(null); log("PASS home") }
            // updfeed:<url> = ask this feed instead of GitHub (empty = GitHub again), right now, like "Check for updates"
            "updfeed" -> { Updates.setTestFeed(this, arg.ifEmpty { null }); show(null); testCheck.intValue++ }
            // save:<Ringtone|Notification|Alarm|Music>[:<startMs>:<lenMs>[:nofade|fade[:<vibe>[:<amount>]]]] on the first song, like the Save button
            "save" -> {
                val a = arg.split(':')
                val use = Use.valueOf(a[0])
                val s = lib.songs.firstOrNull() ?: return log("FAIL save no song")
                val part = Part(a.getOrNull(1)?.toLong() ?: 10_000, a.getOrNull(2)?.toLong() ?: 30_000, a.getOrNull(3) != "nofade")
                val snd = Sound(a.getOrNull(4) ?: "", a.getOrNull(5)?.toInt() ?: 100)
                val t = System.currentTimeMillis()
                val r = withContext(Dispatchers.IO) { runCatching { Tones.save(this@MainActivity, lib, s, part, snd, Tones.suggestedName(s, use), use) } }
                r.onSuccess {
                    val now = Tones.current(this@MainActivity, use)
                    log("PASS save $use uri=${it.uri} ms=${System.currentTimeMillis() - t} default=$now prev=${it.previous}")
                }.onFailure { log("FAIL save $use ${it.javaClass.simpleName}: ${it.message}") }
            }
            // render:<amount>[:<vibe>|all[:<song title>]] = every vibe (or one) on 30 s of a song (default: newest): time, length, peak, no NaN
            "render" -> {
                val a = arg.split(':')
                val amt = a.getOrNull(0)?.toIntOrNull() ?: 100
                val s = (a.getOrNull(2)?.let { t -> lib.songs.firstOrNull { it.title == t } } ?: lib.songs.firstOrNull()) ?: return log("FAIL render no song")
                val part = Part(10_000, minOf(30_000, s.durationMs - 10_000), true)
                val raw = withContext(Dispatchers.Default) { Exporter.decodePart(lib.file(s), part) }
                val names = a.getOrNull(1)?.takeIf { it != "all" }?.let { listOf(it) } ?: Vibes.all.map { it.name }
                var fails = 0
                for (n in names) {
                    val t = System.currentTimeMillis()
                    val out = withContext(Dispatchers.Default) { Exporter.finish(raw, part, Sound(n, amt)) }
                    var peak = 0f; var bad = false; var sq = 0.0
                    for (v in out.data) { if (v.isNaN() || v.isInfinite()) bad = true; peak = maxOf(peak, kotlin.math.abs(v)); sq += v * v }
                    val rms = 20 * kotlin.math.log10(kotlin.math.sqrt(sq / out.data.size) + 1e-9)
                    val ok = !bad && peak in 0.05f..1.0f && out.ms > 1000
                    if (!ok) fails++
                    log("${if (ok) "PASS" else "FAIL"} render $n $amt% ms=${System.currentTimeMillis() - t} len=${out.ms} peak=${"%.2f".format(peak)} rms=${"%.1f".format(rms)}dB")
                }
                log("DONE render fails=$fails")
            }
            // extras[:<song title>] = every "More" setting alone at full, plus a few stacks on a vibe: time, length, peak, loudness
            "extras" -> {
                val title = arg.removeSuffix(":dump"); val dump = arg.endsWith(":dump")   // :dump = also write each result (left side, 16-bit) for noise checks
                val s = (lib.songs.firstOrNull { it.title == title } ?: lib.songs.firstOrNull()) ?: return log("FAIL extras no song")
                val part = Part(if (s.durationMs > 25_000) 10_000 else 0, minOf(30_000, s.durationMs - (if (s.durationMs > 25_000) 10_000 else 0)), false)
                val raw = withContext(Dispatchers.Default) { Exporter.decodePart(lib.file(s), part) }
                val cases = buildList {
                    add("plain" to Sound())
                    add("tone-5" to Sound(extras = Extras(tone = -5f))); add("tone+5" to Sound(extras = Extras(tone = 5f)))
                    add("punch10" to Sound(extras = Extras(punch = 10f))); add("space10" to Sound(extras = Extras(space = 10f)))
                    add("width-5" to Sound(extras = Extras(width = -5f))); add("width+5" to Sound(extras = Extras(width = 5f)))
                    Extras.rooms.forEach { add("room:${it.first}" to Sound(extras = Extras(room = it.first))) }
                    Extras.rooms.forEach { add("room:${it.first}+space10" to Sound(extras = Extras(room = it.first, space = 10f))) }
                    Extras.moves.forEach { add("move:${it.first}" to Sound(extras = Extras(move = it.first))) }
                    Extras.devices.forEach { add("device:${it.first}" to Sound(extras = Extras(device = it.first))) }
                    add("all-max" to Sound("Bass boosted", 150, Extras(5f, 10f, 10f, 5f, "cathedral", "swirl", "car")))
                    Extras.starts.forEach { add("start:${it.first}" to Sound(extras = Extras(start = it.first))) }
                    Extras.ends.forEach { add("end:${it.first}" to Sound(extras = Extras(end = it.first))) }
                    add("swell+tape" to Sound("Lo-fi", 100, Extras(start = "swell", end = "tape")))
                    add("nightcore+hall+punch" to Sound("Nightcore", 100, Extras(punch = 6f, room = "hall")))
                }
                var fails = 0
                // Mix layer: another song on top at -6 dB from 5 s in; and alerts (5 s) with long fades / tape stop
                val other = lib.songs.firstOrNull { it.id != s.id && it.durationMs > 20_000 }
                val layerE = Extras(mixSong = other?.id ?: "", mixFromMs = 20_000, mixAtMs = 5_000, mixDb = -6f)
                val layer = other?.let { withContext(Dispatchers.Default) { Exporter.decodeLayer(lib.file(it), Sound(extras = layerE), part, raw.rate) } }
                val runs = cases.map { Triple(it.first, it.second, null as Long?) } + listOfNotNull(
                    other?.let { Triple("mix:-6dB@5s", Sound(extras = layerE), null) },
                    other?.let { Triple("mix:+6dB+echo", Sound("Nightcore", 100, layerE.copy(mixDb = 6f, end = "echo")), null) },
                    Triple("alert:slow+long", Sound(extras = Extras(start = "slow", end = "long")), 5_000L),
                    Triple("alert:swell+tape", Sound(extras = Extras(start = "swell", end = "tape")), 5_000L),
                )
                for ((n, snd, cap) in runs) {
                    val t = System.currentTimeMillis()
                    val out = withContext(Dispatchers.Default) { Exporter.finish(raw, part, snd, cap, if (n.startsWith("mix")) layer else null) }
                    // loudness of the first and last half second (Start & ending shape these)
                    fun edge(from: Int, to: Int): String { var q = 0.0; for (i in from until to) q += out.data[i] * out.data[i]
                        return "%.0f".format(20 * kotlin.math.log10(kotlin.math.sqrt(q / maxOf(1, to - from)) + 1e-9)) }
                    val hs = out.rate   // half a second of stereo samples
                    val edges = "first=${edge(0, hs)} last=${edge(out.data.size - hs, out.data.size)}"
                    var peak = 0f; var bad = false; var sq = 0.0; var side = 0.0
                    for (i in out.data.indices) { val v = out.data[i]; if (v.isNaN() || v.isInfinite()) bad = true; peak = maxOf(peak, kotlin.math.abs(v)); sq += v * v }
                    for (f in 0 until out.data.size / 2) { val d = out.data[2 * f] - out.data[2 * f + 1]; side += d * d }
                    val rms = 20 * kotlin.math.log10(kotlin.math.sqrt(sq / out.data.size) + 1e-9)
                    val sideDb = 20 * kotlin.math.log10(kotlin.math.sqrt(side / (out.data.size / 2)) + 1e-9)
                    val ok = !bad && peak in 0.05f..1.0f && out.ms > 1000
                    if (!ok) fails++
                    if (dump) java.io.File(filesDir, "x_${n.replace(':', '_')}.raw").outputStream().buffered().use { o ->
                        for (f in 0 until out.data.size / 2) { val v = (out.data[2 * f].coerceIn(-1f, 1f) * 32767).toInt(); o.write(v and 255); o.write(v shr 8 and 255) }
                    }
                    log("${if (ok) "PASS" else "FAIL"} extras $n ms=${System.currentTimeMillis() - t} len=${out.ms} peak=${"%.2f".format(peak)} rms=${"%.1f".format(rms)}dB side=${"%.1f".format(sideDb)}dB $edges")
                }
                log("DONE extras fails=$fails")
            }
            // link:<text or url> = like typing it and pressing Get it / Search (UI path)
            "link" -> { show(null); incomingLink.value = arg; log("PASS link sent") }
            // fetch:<url> = download straight into the library, log time + size; search:<q>; music:<spotify/apple url>
            "fetch" -> {
                val t = System.currentTimeMillis()
                var last = 0
                val r = withContext(Dispatchers.IO) { runCatching { Links.fetch(arg, lib, "youtube", { p, _ -> last = p }, { false }) } }
                r.onSuccess { log("PASS fetch ${it.title} ${it.durationMs}ms file=${it.fileName} size=${lib.file(it).length()} ms=${System.currentTimeMillis() - t}"); show(it.id) }
                    .onFailure { log("FAIL fetch at $last%: ${it.message}") }
            }
            "search" -> {
                val t = System.currentTimeMillis()
                val r = withContext(Dispatchers.IO) { runCatching { Links.search(arg) } }
                r.onSuccess { h -> log("PASS search n=${h.size} ms=${System.currentTimeMillis() - t} first=${h.firstOrNull()?.title} | ${h.firstOrNull()?.url}") }
                    .onFailure { log("FAIL search ${it.message}") }
            }
            "title" -> log("PASS title [${Links.cleanTitle(arg)}]")
            "music" -> {
                val r = withContext(Dispatchers.IO) { runCatching { Links.musicQuery(arg) } }
                r.onSuccess { log("PASS music query=$it") }.onFailure { log("FAIL music ${it.message}") }
            }
            "tones" -> {
                val st = MyTones(this@MainActivity)
                val list = withContext(Dispatchers.IO) { st.alive() }
                list.forEachIndexed { i, t -> log("tone $i ${t.name} ${t.use} ${t.ms}ms vibe=${t.vibe} inUse=${st.inUse(t)}") }
                log("PASS tones n=${list.size}")
            }
            "best" -> {
                val s = (lib.songs.firstOrNull { it.title == arg } ?: lib.songs.firstOrNull()) ?: return log("FAIL best no song")
                val t = System.currentTimeMillis()
                lib.peaksFile(s).delete(); lib.bestFile(s).delete()
                val r = withContext(Dispatchers.Default) { Waveform.analyse(lib.file(s), lib.peaksFile(s), lib.bestFile(s), s.durationMs, LENGTHS) }
                val txt = r.best.entries.joinToString(" ") { (len, v) -> "${len / 1000}s=" + v.joinToString(",") { "%.1f".format(it / 1000.0) } }
                log("${if (r.best.values.any { it.isNotEmpty() }) "PASS" else "FAIL"} best ${s.title} ms=${System.currentTimeMillis() - t} $txt")
            }
            "peaks" -> {
                val s = (lib.songs.firstOrNull { it.title == arg } ?: lib.songs.firstOrNull()) ?: return log("FAIL peaks no song")
                val t = System.currentTimeMillis()
                lib.peaksFile(s).delete()
                val p = withContext(Dispatchers.Default) { Waveform.load(lib.file(s), lib.peaksFile(s), s.durationMs) }
                val flat = p.all { it == p[0] }
                log("${if (flat) "FAIL" else "PASS"} peaks ${s.title} n=${p.size} ms=${System.currentTimeMillis() - t} max=${p.max()} min=${p.min()}")
            }
        }
    }
}

// Screen state as plain text for rememberSaveable
private val PartSaver = androidx.compose.runtime.saveable.Saver<Part?, String>(
    save = { p -> p?.let { "${it.startMs}|${it.lenMs}|${it.fade}" } ?: "" },
    restore = { t -> t.split('|').takeIf { it.size == 3 }?.let { Part(it[0].toLong(), it[1].toLong(), it[2].toBoolean()) } },
)
private val SoundSaver = androidx.compose.runtime.saveable.Saver<Sound, String>(
    save = { soundJson(it).toString() }, restore = { soundFrom(org.json.JSONObject(it)) },
)
private val SavedSaver = androidx.compose.runtime.saveable.Saver<Saved?, String>(
    save = { s -> s?.let { org.json.JSONObject().put("uri", it.uri.toString()).put("name", it.name).put("use", it.use.name)
        .put("previous", it.previous?.toString() ?: "").put("isSet", it.isSet).toString() } ?: "" },
    restore = { t -> if (t.isEmpty()) null else org.json.JSONObject(t).let { o ->
        Saved(Uri.parse(o.getString("uri")), o.getString("name"), Use.valueOf(o.getString("use")),
            o.optString("previous").ifEmpty { null }?.let { Uri.parse(it) }, o.optBoolean("isSet", true)) } },
)
