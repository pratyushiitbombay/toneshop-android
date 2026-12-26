package io.github.pratyushiitbombay.toneshop

import android.content.Intent
import android.media.MediaPlayer
import android.net.Uri
import android.util.Log
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What the link box is doing. Lives in MainActivity so a download keeps going if you switch tabs. */
sealed class LinkState {
    data object Idle : LinkState()
    data class Working(val pct: Int, val line: String) : LinkState()
    data class Results(val query: String, val note: String?, val hits: List<Hit>, val source: String) : LinkState()
    data class Failed(val msg: String) : LinkState()
}

@Composable
fun HomeScreen(
    songs: List<Song>,
    busy: Boolean,
    link: LinkState,
    text: String,
    onText: (String) -> Unit,
    onPickFile: () -> Unit,
    onLink: (String) -> Unit,
    onHit: (Hit, String) -> Unit,
    onStop: () -> Unit,
    onCloseResults: () -> Unit,
    onOpen: (Song) -> Unit,
    onRemove: (Song) -> Unit,
    update: UpdState = UpdState.None,
    onUpdate: () -> Unit = {},
    onLater: () -> Unit = {},
    onCheck: () -> Unit = {},
    checking: Boolean = false,
) {
    val clip = LocalClipboardManager.current
    val working = link is LinkState.Working
    val isSearch = Links.classify(text).let { it is Input.Search }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(Icons.logo, null, tint = C.accent, modifier = Modifier.size(30.dp))
                Text("Toneshop", color = C.ink, fontSize = 24.sp, fontWeight = FontWeight.Bold)
            }
            if (update != UpdState.None) { Spacer(Modifier.height(16.dp)); UpdateCard(update, onUpdate, onLater) }
            Spacer(Modifier.height(24.dp))
            Text("Make a ringtone\nfrom any song", color = C.ink, fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(18.dp))
            Text("A link (YouTube, SoundCloud, Spotify, Apple Music) or a song name", color = C.ink2, fontSize = 14.sp, lineHeight = 19.sp)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = text, onValueChange = onText,
                    placeholder = { Text("Paste or type", color = C.ink3, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    singleLine = true, enabled = !working,
                    trailingIcon = {
                        if (text.isEmpty() && !working) {
                            TextButton(onClick = { clip.getText()?.text?.let { onText(it.trim()) } }) { Text("Paste", color = C.accent, fontSize = 14.sp) }
                        } else if (!working) {
                            IconButton(onClick = { onText(""); onCloseResults() }) { Icon(Icons.close, "Clear", tint = C.ink3, modifier = Modifier.size(18.dp)) }
                        }
                    },
                    keyboardOptions = KeyboardOptions(imeAction = if (isSearch) ImeAction.Search else ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { onLink(text) }, onSearch = { onLink(text) }),
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = C.ink, unfocusedTextColor = C.ink, disabledTextColor = C.ink2,
                        focusedContainerColor = C.field, unfocusedContainerColor = C.field, disabledContainerColor = C.field,
                        focusedBorderColor = C.onBd, unfocusedBorderColor = C.line2, disabledBorderColor = C.line, cursorColor = C.accent,
                    ),
                    modifier = Modifier.weight(1f).heightIn(min = 52.dp),
                )
                Button(
                    onClick = { onLink(text) }, enabled = !working && text.isNotBlank(), shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = C.accent, contentColor = C.accentInk,
                        disabledContainerColor = C.raised, disabledContentColor = C.ink3),
                    modifier = Modifier.height(56.dp),
                ) { Text(if (isSearch) "Search" else "Get it", fontSize = 16.sp, fontWeight = FontWeight.Medium) }
            }
            when (link) {
                is LinkState.Working -> Column(Modifier.padding(top = 12.dp)) {
                    LinearProgressIndicator(
                        progress = { link.pct / 100f }, color = C.accent, trackColor = C.raised,
                        modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)),
                    )
                    Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(link.line, color = C.ink2, fontSize = 14.sp, modifier = Modifier.weight(1f))
                        TextButton(onClick = onStop) { Text("Stop", color = C.ink, fontSize = 14.sp) }
                    }
                }
                is LinkState.Failed -> Text(link.msg, color = C.danger, fontSize = 14.sp, lineHeight = 19.sp, modifier = Modifier.padding(top = 10.dp))
                is LinkState.Results -> Row(Modifier.padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        (link.note?.let { "$it. " } ?: "") + if (link.hits.isEmpty()) "Nothing found for \u201c${link.query}\u201d." else "Pick one:",
                        color = C.ink2, fontSize = 14.sp, lineHeight = 19.sp, modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = onCloseResults, modifier = Modifier.size(40.dp)) { Icon(Icons.close, "Close", tint = C.ink2, modifier = Modifier.size(18.dp)) }
                }
                else -> {}
            }
        }
        if (link is LinkState.Results) {
            items(link.hits, key = { "hit:" + it.url }) { h -> HitRow(h) { onHit(h, link.source) } }
        }
        item {
            Row(Modifier.padding(vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                HorizontalDivider(Modifier.weight(1f), color = C.line)
                Text("or", color = C.ink3, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 10.dp))
                HorizontalDivider(Modifier.weight(1f), color = C.line)
            }
            OutlinedButton(
                onClick = onPickFile, enabled = !busy,
                shape = RoundedCornerShape(14.dp), border = BorderStroke(1.dp, C.line2),
                colors = ButtonDefaults.outlinedButtonColors(containerColor = C.card, contentColor = C.ink),
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) {
                if (busy) {
                    CircularProgressIndicator(Modifier.size(18.dp), color = C.accent, strokeWidth = 2.dp)
                    Spacer(Modifier.width(10.dp))
                    Text("Adding the song…", fontSize = 16.sp)
                } else {
                    Icon(Icons.note, null, Modifier.size(20.dp))
                    Spacer(Modifier.width(10.dp))
                    Text("Pick a song from your phone", fontSize = 16.sp, fontWeight = FontWeight.Medium)
                }
            }
            Spacer(Modifier.height(28.dp))
            Text("YOUR SONGS", color = C.ink2, fontSize = 14.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.8.sp)
            Spacer(Modifier.height(8.dp))
            if (songs.isEmpty()) {
                Text("Songs you add show up here.", color = C.ink3, fontSize = 15.sp, modifier = Modifier.padding(vertical = 12.dp))
            }
        }
        items(songs, key = { it.id }) { s -> SongRow(s, java.io.File(LocalContext.current.filesDir, "library/${s.id}.jpg"), onRemove = { onRemove(s) }) { onOpen(s) } }
        item {
            Row(Modifier.fillMaxWidth().padding(top = 28.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                Text("Toneshop ${BuildConfig.VERSION_NAME}", color = C.ink3, fontSize = 13.sp)
                Text(" · ", color = C.ink3, fontSize = 13.sp)
                TextButton(onClick = onCheck, enabled = !checking) {
                    Text(if (checking) "Checking…" else "Check for updates", color = C.ink2, fontSize = 13.sp)
                }
            }
        }
    }
}

/** "Toneshop 1.5 is available": what's new + Update / Later; then the download bar, Android's one-time permission, installing. */
@Composable
private fun UpdateCard(u: UpdState, onUpdate: () -> Unit, onLater: () -> Unit) {
    val info = when (u) { is UpdState.Available -> u.info; is UpdState.Downloading -> u.info; is UpdState.NeedsPermission -> u.info
        is UpdState.Installing -> u.info; UpdState.None -> return }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(C.card).border(1.dp, C.line2, RoundedCornerShape(16.dp)).padding(16.dp)) {
        Text("Toneshop ${info.version} is available", color = C.ink, fontSize = 17.sp, fontWeight = FontWeight.Medium)
        when (u) {
            is UpdState.Downloading -> {
                Spacer(Modifier.height(12.dp))
                LinearProgressIndicator(progress = { u.pct / 100f }, color = C.accent, trackColor = C.raised,
                    modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)))
                Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Downloading… ${u.pct}%", color = C.ink2, fontSize = 14.sp, modifier = Modifier.weight(1f))
                    TextButton(onClick = onLater) { Text("Stop", color = C.ink, fontSize = 14.sp) }
                }
            }
            is UpdState.Installing -> Text("Installing… Toneshop closes when it's done. Open it again for the new version.", color = C.ink2, fontSize = 14.sp,
                lineHeight = 19.sp, modifier = Modifier.padding(top = 6.dp))
            else -> {
                val text = if (u is UpdState.NeedsPermission)
                    "Android asks once: turn on \u201cAllow from this source\u201d for Toneshop, then come back here."
                else "Takes a few seconds. Your songs and tones stay as they are."
                Text(text, color = C.ink2, fontSize = 14.sp, lineHeight = 19.sp, modifier = Modifier.padding(top = 6.dp))
                if (u is UpdState.Available && info.notes.isNotBlank())
                    Text(info.notes, color = C.ink2, fontSize = 14.sp, lineHeight = 20.sp, modifier = Modifier.padding(top = 10.dp))
                (u as? UpdState.Available)?.error?.let { Text(it, color = C.danger, fontSize = 14.sp, lineHeight = 19.sp, modifier = Modifier.padding(top = 10.dp)) }
                Row(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(onClick = onUpdate, shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = C.accent, contentColor = C.accentInk), modifier = Modifier.height(44.dp)) {
                        Text(if (u is UpdState.NeedsPermission) "Open the setting" else "Update", fontSize = 15.sp, fontWeight = FontWeight.Medium)
                    }
                    TextButton(onClick = onLater, modifier = Modifier.height(44.dp)) { Text("Later", color = C.ink, fontSize = 15.sp) }
                }
            }
        }
    }
}

@Composable
private fun HitRow(h: Hit, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(vertical = 8.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        NetImage(h.thumb, Modifier.size(96.dp, 54.dp).clip(RoundedCornerShape(8.dp)).background(C.raised))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(h.title, color = C.ink, fontSize = 15.sp, lineHeight = 19.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(listOf(h.channel, formatTime(h.durationS * 1000)).filter { it.isNotBlank() }.joinToString(" · "),
                color = C.ink3, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** A small picture from the web (search thumbnails). Kept in memory while the app runs. */
@Composable
fun NetImage(url: String?, modifier: Modifier) {
    val bmp by produceState<android.graphics.Bitmap?>(ImageCache.get(url), url) {
        if (value == null && url != null) value = withContext(Dispatchers.IO) { ImageCache.load(url) }
    }
    Box(modifier) {
        bmp?.let { androidx.compose.foundation.Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
    }
}

/** A small picture file on the phone (song pictures), read off the main thread and kept in memory. */
@Composable
fun fileImage(f: java.io.File): android.graphics.Bitmap? {
    val key = f.path
    val v by produceState(ImageCache.get(key), key) {
        if (value == null) value = withContext(Dispatchers.IO) {
            if (f.exists()) android.graphics.BitmapFactory.decodeFile(f.path)?.also { ImageCache.put(key, it) } else null
        }
    }
    return v
}

object ImageCache {
    fun put(key: String, b: android.graphics.Bitmap) { mem.put(key, b) }
    private val mem = android.util.LruCache<String, android.graphics.Bitmap>(60)
    fun get(url: String?) = url?.let { mem.get(it) }
    fun load(url: String): android.graphics.Bitmap? = runCatching {
        val c = java.net.URL(url).openConnection() as java.net.HttpURLConnection
        c.connectTimeout = 10_000; c.readTimeout = 10_000
        c.inputStream.use { android.graphics.BitmapFactory.decodeStream(it) }?.also { mem.put(url, it) }
    }.getOrNull()
}

@Composable
private fun SongRow(s: Song, art: java.io.File, onRemove: () -> Unit, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 68.dp).clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(48.dp).clip(RoundedCornerShape(10.dp)).background(tileColor(s.id)), contentAlignment = Alignment.Center) {
            val pic = fileImage(art)
            if (pic != null) androidx.compose.foundation.Image(pic.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            else Icon(Icons.note, null, tint = C.ink, modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(s.title, color = C.ink, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("${formatTime(s.durationMs)} · ${sourceLabel(s.source)}", color = C.ink3, fontSize = 13.sp)
        }
        IconButton(onClick = onRemove, modifier = Modifier.size(44.dp)) { Icon(Icons.trash, "Remove", tint = C.ink3, modifier = Modifier.size(19.dp)) }
    }
}

/** "Removed <song> · Undo" bar above the bottom tabs. */
@Composable
fun UndoBar(text: String, onUndo: () -> Unit) {
    Row(
        Modifier.padding(horizontal = 12.dp, vertical = 8.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(C.raised)
            .padding(start = 16.dp, end = 4.dp).heightIn(min = 52.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, color = C.ink, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        TextButton(onClick = onUndo) { Text("Undo", color = C.accent, fontSize = 15.sp, fontWeight = FontWeight.Medium) }
    }
}

/** Every tone made with Toneshop: what it's set as right now, Play, Share, Delete. */
@Composable
fun TonesScreen() {
    val ctx = LocalContext.current
    val store = remember { MyTones(ctx) }
    var tones by remember { mutableStateOf<List<Tone>?>(null) }
    var uses by remember { mutableStateOf<Map<String, List<Use>>>(emptyMap()) }
    var people by remember { mutableStateOf<Map<String, List<String>>>(emptyMap()) }
    var playingUri by remember { mutableStateOf<String?>(null) }
    var renaming by remember { mutableStateOf<Tone?>(null) }
    // Delete = Undo bar for 6 s (like songs): the phone stops using it at once, the file goes when the bar does
    var deleted by remember { mutableStateOf<MyTones.Retired?>(null) }
    val appScope = remember { kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.IO) }
    fun finishDelete(r: MyTones.Retired) {
        tones = tones?.filter { it.uri != r.tone.uri }   // off the list for good (not back from the old list)
        appScope.launch { store.remove(r.tone) }
    }
    DisposableEffect(Unit) { onDispose { deleted?.let { finishDelete(it) } } }   // leaving the screen = no more Undo
    LaunchedEffect(deleted) {
        val r = deleted ?: return@LaunchedEffect
        kotlinx.coroutines.delay(6000)
        if (deleted == r) { deleted = null; finishDelete(r) }
    }
    val player = remember { MediaPlayer() }
    val scope = rememberCoroutineScope()
    DisposableEffect(Unit) { onDispose { player.release() } }

    suspend fun reload() {
        val list = withContext(Dispatchers.IO) { store.alive() }
        uses = withContext(Dispatchers.IO) { list.associate { it.uri to store.inUse(it) } }
        people = withContext(Dispatchers.IO) { list.associate { it.uri to ContactTones.using(ctx, Uri.parse(it.uri)).map { p -> p.second } } }
        tones = list
    }
    LaunchedEffect(Unit) { reload() }

    // "Use again": a short "It's your ringtone again · Undo" bar at the bottom
    var undo by remember { mutableStateOf<Pair<String, () -> Unit>?>(null) }
    LaunchedEffect(undo) { if (undo != null) { kotlinx.coroutines.delay(6000); undo = null } }
    var waiting by remember { mutableStateOf<Tone?>(null) }
    fun useNow(t: Tone) {
        val prev = Tones.current(ctx, t.use)
        runCatching { Tones.set(ctx, t.use, Uri.parse(t.uri)) }
            .onSuccess {
                undo = "It's your ${t.use.short} again" to { runCatching { Tones.set(ctx, t.use, prev) }; scope.launch { reload() } }
                scope.launch { reload() }
            }
            .onFailure { Log.w("Toneshop", "use again", it); Toast.makeText(ctx, "Couldn't change the sound.", Toast.LENGTH_SHORT).show() }
    }
    val settings = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()) {
        val t = waiting; waiting = null
        if (t != null && Tones.canSet(ctx)) useNow(t)
    }
    val pickContact = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.PickContact()) { c ->
        val t = waiting; waiting = null
        if (c == null || t == null) return@rememberLauncherForActivityResult
        val info = ContactTones.info(ctx, c)
        val name = info?.first ?: "This contact"
        runCatching { ContactTones.set(ctx, c, t.uri) }
            .onSuccess {
                undo = "It's ${possessive(name)} ringtone now" to { runCatching { ContactTones.set(ctx, c, info?.second) }; scope.launch { reload() } }
                scope.launch { reload() }
            }
            .onFailure { Toast.makeText(ctx, "Couldn't change that contact's ringtone.", Toast.LENGTH_SHORT).show() }
    }
    val contactsPerm = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions()) { res ->
        if (res.values.all { it }) pickContact.launch(null)
        else {
            waiting = null
            val act = ctx as? android.app.Activity
            val forGood = act != null && ContactTones.perms.none { act.shouldShowRequestPermissionRationale(it) }
            if (forGood) {
                // Android won't ask again: open Toneshop's settings page so Contacts can be allowed there
                Toast.makeText(ctx, "Allow Contacts under Permissions, then come back.", Toast.LENGTH_LONG).show()
                ctx.startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + ctx.packageName)))
            } else Toast.makeText(ctx, "Toneshop needs your contacts to give someone a ringtone.", Toast.LENGTH_LONG).show()
        }
    }
    fun useAgain(t: Tone) {
        waiting = t
        when {
            t.use == Use.Contact -> if (ContactTones.allowed(ctx)) pickContact.launch(null) else contactsPerm.launch(ContactTones.perms)
            Tones.canSet(ctx) -> { waiting = null; useNow(t) }
            else -> {
                Toast.makeText(ctx, "Turn on \"Allow modifying system settings\", then come back.", Toast.LENGTH_LONG).show()
                settings.launch(Intent(android.provider.Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:" + ctx.packageName)))
            }
        }
    }

    fun deleteTone(t: Tone) {
        if (playingUri == t.uri) { player.stop(); playingUri = null }
        deleted?.let { finishDelete(it) }   // a second delete ends the first one's Undo
        scope.launch {
            val r = withContext(Dispatchers.IO) { store.retire(t) }
            undo = null; deleted = r; reload()
        }
    }

    fun play(t: Tone) {
        if (playingUri == t.uri) { player.stop(); playingUri = null; return }
        runCatching {
            player.reset(); player.setDataSource(ctx, Uri.parse(t.uri)); player.prepare(); player.start()
            player.setOnCompletionListener { playingUri = null }
            playingUri = t.uri
        }.onFailure { Log.w("Toneshop", "play tone", it); Toast.makeText(ctx, "Couldn't play that tone.", Toast.LENGTH_SHORT).show() }
    }

    Box(Modifier.fillMaxSize()) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 80.dp)) {
        item {
            Text("My tones", color = C.ink, fontSize = 24.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(16.dp))
            when {
                tones == null -> {}
                tones!!.isEmpty() -> Text("Tones you save show up here, with where each one is in use.", color = C.ink3, fontSize = 15.sp)
            }
        }
        items((tones ?: emptyList()).filter { it.uri != deleted?.tone?.uri }, key = { it.uri }) { t ->
            ToneRow(t, uses[t.uri].orEmpty(), people[t.uri].orEmpty(), playingUri == t.uri, onPlay = { play(t) },
                onShare = {
                    val send = Intent(Intent.ACTION_SEND).setType("audio/mp4").putExtra(Intent.EXTRA_STREAM, Uri.parse(t.uri))
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    ctx.startActivity(shareChooser(ctx, send, "Share the tone"))
                },
                onDelete = { deleteTone(t) }, onUse = { useAgain(t) }, onRename = { renaming = t })
        }
    }
    undo?.takeIf { deleted == null }?.let { (text, back) ->
        Box(Modifier.align(Alignment.BottomCenter)) { UndoBar(text) { back(); undo = null } }
    }
    deleted?.let { r ->
        val back = when {
            r.uses.isNotEmpty() -> " · old ${r.uses.joinToString(" + ") { it.short }} is back"
            r.contacts.isNotEmpty() -> " · contacts use your normal ringtone"
            else -> ""
        }
        Box(Modifier.align(Alignment.BottomCenter)) {
            UndoBar("Deleted ${r.tone.name}$back") {
                deleted = null
                scope.launch { withContext(Dispatchers.IO) { store.unretire(r) }; reload() }
            }
        }
    }
    }

    renaming?.let { t ->
        RenameDialog(t.name, onDismiss = { renaming = null }) { n ->
            renaming = null
            if (n == t.name) return@RenameDialog
            scope.launch {
                val r = withContext(Dispatchers.IO) { runCatching { store.rename(t, n) } }
                r.onFailure { Log.w("Toneshop", "rename", it); Toast.makeText(ctx, "Couldn't rename that tone.", Toast.LENGTH_SHORT).show() }
                reload()
            }
        }
    }
}

@Composable
private fun ToneRow(t: Tone, inUse: List<Use>, people: List<String>, playing: Boolean, onPlay: () -> Unit, onShare: () -> Unit, onDelete: () -> Unit, onUse: () -> Unit,
                    onRename: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 72.dp).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(48.dp).clip(RoundedCornerShape(10.dp)).background(Vibes.find(t.vibe)?.color ?: tileColor(t.uri)), contentAlignment = Alignment.Center) {
            Icon(Icons.bell, null, tint = C.ink, modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            // Name + a small pencil right after it: tap to rename
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(t.name, color = C.ink, fontSize = 16.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false))
                IconButton(onClick = onRename, modifier = Modifier.size(36.dp)) { Icon(Icons.pencil, "Rename", tint = C.ink3, modifier = Modifier.size(16.dp)) }
            }
            val labels = listOfNotNull(
                inUse.takeIf { it.isNotEmpty() }?.let { "Your " + it.joinToString(" + ") { u -> u.short } },
                people.takeIf { it.isNotEmpty() }?.let { possessive(if (it.size > 2) "${it[0]}, ${it[1]} +${it.size - 2}" else it.joinToString(" and ")) + " ringtone" },
            )
            if (labels.isNotEmpty()) {
                Text(labels.joinToString(" · "), color = C.okInk, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(listOfNotNull("${formatTime(t.ms)}", t.vibe.ifEmpty { null }, if (labels.isEmpty()) t.use.saved else null).joinToString(" · "),
                color = C.ink3, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            // Not in use any more: one tap puts it back
            if (labels.isEmpty() && t.use != Use.Music) {
                Text(when (t.use) { Use.Contact -> "Pick a contact"; Use.Notification -> "Use for notifications"; else -> "Use as ${t.use.short}" }, maxLines = 1,
                    color = C.accent, fontSize = 13.sp, fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(top = 4.dp).minimumInteractiveComponentSize().clip(RoundedCornerShape(10.dp))
                        .border(1.dp, C.accent.copy(alpha = .5f), RoundedCornerShape(10.dp)).clickable(onClick = onUse)
                        .padding(horizontal = 12.dp, vertical = 9.dp))
            }
        }
        RowButton(if (playing) Icons.pause else Icons.play, if (playing) "Stop" else "Play", onPlay)
        RowButton(Icons.share, "Share", onShare)
        RowButton(Icons.trash, "Delete", onDelete)
    }
}

@Composable
private fun RowButton(icon: ImageVector, desc: String, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(44.dp)) { Icon(icon, desc, tint = C.ink2, modifier = Modifier.size(19.dp)) }
}

@Composable
fun BottomNav(onHome: Boolean, goHome: () -> Unit, goTones: () -> Unit) {
    HorizontalDivider(color = C.line)
    Row(
        Modifier.fillMaxWidth().background(C.panel).navigationBarsPadding().height(80.dp),
    ) {
        NavItem("Add a song", Icons.plus, onHome, Modifier.weight(1f), goHome)
        NavItem("My tones", Icons.bell, !onHome, Modifier.weight(1f), goTones)
    }
}

@Composable
private fun NavItem(label: String, icon: ImageVector, on: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier.fillMaxHeight().clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        Box(
            Modifier.size(64.dp, 32.dp).clip(RoundedCornerShape(16.dp)).background(if (on) C.accent.copy(alpha = .18f) else C.panel),
            contentAlignment = Alignment.Center,
        ) { Icon(icon, null, tint = if (on) C.accent else C.ink2, modifier = Modifier.size(22.dp)) }
        Spacer(Modifier.height(4.dp))
        Text(label, color = if (on) C.ink else C.ink2, fontSize = 12.sp, fontWeight = FontWeight.Medium)
    }
}

/** The share sheet without Toneshop itself in it (sharing a tone back into Toneshop would add it as a song). */
fun shareChooser(ctx: android.content.Context, send: Intent, title: String): Intent =
    Intent.createChooser(send, title).putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS,
        arrayOf(android.content.ComponentName(ctx, MainActivity::class.java)))

/** Rename a tone: the name field, Save / Cancel. */
@Composable
private fun RenameDialog(current: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var name by remember { mutableStateOf(androidx.compose.ui.text.input.TextFieldValue(current, androidx.compose.ui.text.TextRange(0, current.length))) }
    val n = name.text.trim()
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = C.card, titleContentColor = C.ink, textContentColor = C.ink2,
        shape = RoundedCornerShape(20.dp), title = { Text("Rename tone", fontSize = 20.sp, fontWeight = FontWeight.Medium) },
        text = {
            Column {
                OutlinedTextField(
                    value = name, onValueChange = { name = it.copy(text = it.text.replace(Regex("[/\\\\:*?\"<>|]"), "").take(80)) },
                    singleLine = true, shape = RoundedCornerShape(14.dp),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { if (n.isNotEmpty()) onSave(n) }),
                    colors = OutlinedTextFieldDefaults.colors(focusedTextColor = C.ink, unfocusedTextColor = C.ink, focusedBorderColor = C.onBd,
                        unfocusedBorderColor = C.line2, focusedContainerColor = C.field, unfocusedContainerColor = C.field, cursorColor = C.accent),
                    modifier = Modifier.focusRequester(focus),
                )
                Text("Where it's in use stays the same.", color = C.ink3, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
            }
        },
        confirmButton = { TextButton(onClick = { onSave(n) }, enabled = n.isNotEmpty()) { Text("Save", color = if (n.isNotEmpty()) C.accent else C.ink3) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = C.ink) } },
    )
}
