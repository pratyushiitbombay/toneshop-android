package io.github.pratyushiitbombay.toneshop

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.roundToInt
import androidx.compose.ui.draw.rotate

@OptIn(ExperimentalMaterial3Api::class)
/** Step 2 (optional): pick a vibe tile and how much of it. Play hears it; holding Play hears the plain part. */
@Composable
fun SoundScreen(song: Song, lib: Library, part: Part, sound: Sound, onSound: (Sound) -> Unit, onBack: () -> Unit, onNext: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val store = remember { MyStyles(ctx) }
    var styles by remember { mutableStateOf(store.all()) }
    var naming by remember { mutableStateOf(false) }          // "Save this sound" dialog
    var deleting by remember { mutableStateOf<Style?>(null) }
    var more by remember { mutableStateOf(!sound.extras.isEmpty) }
    val tabs = Vibes.tabs + MINE
    var tab by remember { mutableStateOf(if (sound.mine.isNotEmpty()) MINE else Vibes.tabOf(sound.vibe) ?: Vibes.tabs[0]) }
    var amount by remember(sound.vibe) { mutableFloatStateOf(sound.amount.toFloat()) }
    val player = remember { PreviewPlayer() }
    var playing by remember { mutableStateOf(false) }
    var raw by remember(part) { mutableStateOf<Exporter.Pcm?>(null) }
    var rendering by remember { mutableStateOf(true) }
    var failed by remember { mutableStateOf(false) }
    DisposableEffect(Unit) {
        player.onEnd = { playing = false }
        onDispose { player.release() }
    }

    // Read the part once; every sound change re-uses it.
    LaunchedEffect(part) {
        runCatching { withContext(Dispatchers.Default) { Exporter.decodePart(lib.file(song), part) } }
            .onSuccess { r -> raw = r; player.dry = withContext(Dispatchers.Default) { Exporter.finish(r, part, Sound()) } }
            .onFailure { Log.w("Toneshop", "preview read", it); failed = true; rendering = false }
    }
    // Mix layer for the preview: decoded once per song + start point
    var layerKey by remember { mutableStateOf("") }
    var layer by remember { mutableStateOf<Exporter.Pcm?>(null) }
    LaunchedEffect(raw, sound) {
        val r = raw ?: return@LaunchedEffect
        val e = sound.extras
        val key = if (e.mixSong.isEmpty()) "" else "${e.mixSong}|${e.mixFromMs}|${e.mixAtMs}|${Fx.of(sound).speed}"
        if (key != layerKey) {
            layer = if (key.isEmpty()) null else lib.find(e.mixSong)?.let { s ->
                runCatching { withContext(Dispatchers.Default) { Exporter.decodeLayer(lib.file(s), sound, part, r.rate) } }
                    .onFailure { Log.w("Toneshop", "mix layer", it) }.getOrNull()
            }
            layerKey = key
        }
        rendering = true
        delay(120) // a quick second tap shouldn't start two renders
        val t = System.currentTimeMillis()
        val wet = if (sound.plain) null else runCatching { withContext(Dispatchers.Default) { Exporter.finish(r, part, sound, layer = layer) } }
            .onFailure { Log.w("Toneshop", "preview render", it) }.getOrNull()
        Log.i("Toneshop", "preview ${sound.label.ifEmpty { "plain" }} ${sound.amount}% ${sound.extras} ${System.currentTimeMillis() - t} ms")
        player.wet = wet
        rendering = false
    }

    fun pick(v: Vibe) {
        // A second tap on the chosen tile takes the vibe off (extras from "More" stay).
        onSound(if (sound.vibe == v.name && sound.mine.isEmpty()) sound.copy(vibe = "", mine = "") else sound.copy(vibe = v.name, amount = 100, mine = ""))
    }
    fun extras(e: Extras) = onSound(sound.copy(extras = e, mine = ""))

    Column(Modifier.fillMaxSize()) {
        StepHeader(song.title, "${"%.0f".format(part.lenMs / 1000f)} s part from ${formatTime(part.startMs)}", step = 2, onBack = { player.stop(); onBack() })
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            Column(Modifier.padding(horizontal = 20.dp).padding(top = 10.dp)) {
                Text("Step 2 of 3 · optional", color = C.ink2, fontSize = 13.sp)
                Text("Shape the sound", color = C.ink, fontSize = 26.sp, fontWeight = FontWeight.Medium)
            }
            Row(
                Modifier.padding(top = 16.dp).horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                tabs.forEach { t ->
                    val on = t == tab
                    val dot = t != tab && (if (sound.mine.isNotEmpty()) t == MINE else Vibes.tabOf(sound.vibe) == t)
                    OutlinedButton(
                        onClick = { tab = t }, shape = RoundedCornerShape(20.dp), modifier = Modifier.height(40.dp),
                        border = BorderStroke(1.dp, if (on) C.onBd else C.line2),
                        colors = ButtonDefaults.outlinedButtonColors(containerColor = if (on) C.onBg else Color.Transparent, contentColor = C.ink),
                        contentPadding = PaddingValues(horizontal = 16.dp),
                    ) {
                        Text(t, fontSize = 14.sp, fontWeight = if (on) FontWeight.Medium else FontWeight.Normal)
                        if (dot) { Spacer(Modifier.width(6.dp)); Box(Modifier.size(6.dp).clip(CircleShape).background(C.ink)) }
                    }
                }
            }
            Column(Modifier.padding(horizontal = 20.dp).padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (tab == MINE) {
                    if (styles.isEmpty()) Text("Save a sound you like, then use it again on any song.", color = C.ink2, fontSize = 14.sp)
                    (styles.map { it as Style? } + null).chunked(2).forEach { row ->
                        Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            row.forEach { st ->
                                if (st == null) SaveTile(!sound.plain, Modifier.weight(1f)) { naming = true }
                                else StyleTile(st, st.name == sound.mine, Modifier.weight(1f), onDelete = { deleting = st }) {
                                    // A mix song that was removed since (or is this very song) is simply left out
                                    val e = st.sound.extras
                                    val ok = e.mixSong.isEmpty() || (e.mixSong != song.id && lib.find(e.mixSong) != null)
                                    val use = if (ok) st.sound else st.sound.copy(extras = e.copy(mixSong = ""))
                                    onSound(if (sound.mine == st.name) Sound() else use.copy(mine = st.name))
                                }
                            }
                            if (row.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                } else Vibes.inTab(tab).chunked(2).forEach { row ->
                    Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        row.forEach { v -> Tile(v, v.name == sound.vibe && sound.mine.isEmpty(), Modifier.weight(1f)) { pick(v) } }
                        if (row.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
            if (sound.vibe.isNotEmpty()) {
                Column(Modifier.padding(horizontal = 20.dp).padding(top = 20.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Amount", color = C.ink, fontSize = 15.sp)
                        Text("${amount.roundToInt()}%", color = C.ink2, fontSize = 15.sp)
                    }
                    Slider(
                        value = amount, onValueChange = { amount = it }, valueRange = 0f..150f, steps = 29,
                        onValueChangeFinished = { onSound(sound.copy(amount = amount.roundToInt(), mine = "")) },
                        thumb = { Box(Modifier.size(24.dp).clip(CircleShape).background(C.accent)) },
                        track = { st ->
                            SliderDefaults.Track(
                                sliderState = st, modifier = Modifier.height(4.dp), drawStopIndicator = null, thumbTrackGapSize = 0.dp,
                                drawTick = { _, _ -> },
                                colors = SliderDefaults.colors(activeTrackColor = C.accent, inactiveTrackColor = C.raised),
                            )
                        },
                    )
                }
            }
            Row(Modifier.padding(horizontal = 20.dp).padding(top = 8.dp, bottom = 20.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Wide("Surprise me", Modifier.weight(1f)) {
                    val pool = Vibes.all.filter { it.tab != "Ringtone" && it.name != sound.vibe }
                    val v = pool.random()
                    tab = v.tab
                    onSound(sound.copy(vibe = v.name, amount = 100, mine = ""))
                }
                Wide("Plain song", Modifier.weight(1f), enabled = !sound.plain) { onSound(Sound()) }
            }
            MoreSection(sound.extras, more, lib.songs.filter { it.id != song.id }, part.lenMs, onToggle = { more = !more }, onChange = { extras(it) })
            Spacer(Modifier.height(20.dp))
        }

        if (naming) NameDialog(sound, styles, onDismiss = { naming = false }) { name ->
            styles = store.save(name, sound); naming = false; tab = MINE
            onSound(sound.copy(mine = name))
        }
        deleting?.let { st ->
            AlertDialog(
                onDismissRequest = { deleting = null }, containerColor = C.card, titleContentColor = C.ink, textContentColor = C.ink2,
                shape = RoundedCornerShape(20.dp), title = { Text("Delete ${st.name}?", fontSize = 20.sp, fontWeight = FontWeight.Medium) },
                text = { Text("Tones you already made with it stay as they are.") },
                confirmButton = { TextButton(onClick = {
                    styles = store.delete(st.name); deleting = null
                    if (sound.mine == st.name) onSound(sound.copy(mine = ""))
                }) { Text("Delete", color = C.danger) } },
                dismissButton = { TextButton(onClick = { deleting = null }) { Text("Keep it", color = C.ink) } },
            )
        }

        // Bottom bar: tap Play to hear it, hold Play to hear the plain part.
        HorizontalDivider(color = C.line)
        Row(
            Modifier.fillMaxWidth().background(C.deep).navigationBarsPadding().padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 18.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            var holding by remember { mutableStateOf(false) }
            // "Original" button: tap = hear the plain part, tap again = back to your sound (holding Play still works too)
            var originalOn by remember { mutableStateOf(false) }
            LaunchedEffect(sound) { if (originalOn) { originalOn = false; player.original = false } }   // a new vibe = hear it
            Box(
                Modifier.size(56.dp).clip(CircleShape).background(if (holding) C.ink3 else C.raised)
                    .semantics { contentDescription = if (playing) "Stop" else "Play"; role = Role.Button }
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onPress = {
                                var held = false
                                var startedHere = false
                                coroutineScope {
                                    val job = launch {
                                        delay(300)
                                        held = true; holding = true; player.original = true
                                        if (!player.isPlaying) { player.play(); playing = true; startedHere = true }
                                    }
                                    tryAwaitRelease()
                                    job.cancel()
                                }
                                if (held) {
                                    holding = false; player.original = originalOn
                                    if (startedHere) { player.stop(); playing = false }
                                }
                            },
                            onTap = {
                                if (player.isPlaying) { player.stop(); playing = false } else if (player.dry != null) { player.play(); playing = true }
                            },
                        )
                    },
                contentAlignment = Alignment.Center,
            ) { Icon(if (playing && !holding) Icons.pause else Icons.play, null, tint = C.ink, modifier = Modifier.size(22.dp)) }
            Box(Modifier.weight(1f)) {
                when {
                    failed -> Text("Couldn't read\nthis part", color = C.ink2, fontSize = 14.sp, lineHeight = 18.sp)
                    rendering && !sound.plain -> Text("Getting the\nsound ready…", color = C.ink2, fontSize = 14.sp, lineHeight = 18.sp)
                    sound.plain -> Text("Pick a vibe\nto change it", color = C.ink2, fontSize = 14.sp, lineHeight = 18.sp)
                    else -> {
                        val on = originalOn || holding
                        Row(
                            Modifier.minimumInteractiveComponentSize().height(40.dp).clip(RoundedCornerShape(20.dp))
                                .background(if (on) C.onBg else Color.Transparent)
                                .border(1.dp, if (on) C.onBd else C.line2, RoundedCornerShape(20.dp))
                                .clickable {
                                    originalOn = !originalOn; player.original = originalOn
                                    if (originalOn && !player.isPlaying && player.dry != null) { player.play(); playing = true }
                                }
                                .semantics { contentDescription = if (on) "Original on: tap for your sound" else "Hear the original"; role = Role.Button }
                                .padding(horizontal = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (on) { Icon(Icons.check, null, tint = C.ink, modifier = Modifier.size(14.dp)); Spacer(Modifier.width(6.dp)) }
                            Text("Original", color = C.ink, fontSize = 14.sp, fontWeight = if (on) FontWeight.Medium else FontWeight.Normal)
                        }
                    }
                }
            }
            Button(
                onClick = { player.stop(); playing = false; onNext() }, shape = RoundedCornerShape(28.dp), modifier = Modifier.height(56.dp),
                colors = ButtonDefaults.buttonColors(containerColor = C.accent, contentColor = C.accentInk),
            ) { Text("Next", fontSize = 16.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(horizontal = 8.dp)) }
        }
    }
}

@Composable
private fun Tile(v: Vibe, on: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier.fillMaxHeight().heightIn(min = 96.dp).clip(RoundedCornerShape(16.dp)).background(v.color)
            .border(2.dp, if (on) C.ink else Color.Transparent, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick).padding(14.dp),
    ) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
            Text(v.name, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(v.sub, color = Color.White.copy(alpha = .85f), fontSize = 13.sp, lineHeight = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(end = if (on) 30.dp else 0.dp))
        }
        if (on) {
            Box(Modifier.align(Alignment.BottomEnd).offset(x = 4.dp, y = 4.dp).size(26.dp).clip(CircleShape).background(C.ink), contentAlignment = Alignment.Center) {
                Icon(Icons.check, "Chosen", tint = C.bg, modifier = Modifier.size(16.dp))
            }
        }
    }
}

private const val MINE = "Mine"

@Composable
private fun StyleTile(st: Style, on: Boolean, modifier: Modifier, onDelete: () -> Unit, onClick: () -> Unit) {
    val hue = ((st.name.hashCode() and 0x7fffffff) % 360).toFloat()
    Box(
        modifier.fillMaxHeight().heightIn(min = 96.dp).clip(RoundedCornerShape(16.dp)).background(oklch(0.42f, 0.10f, hue))
            .border(2.dp, if (on) C.ink else Color.Transparent, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick).padding(start = 14.dp, top = 14.dp, bottom = 14.dp, end = 4.dp),
    ) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
            Row(verticalAlignment = Alignment.Top) {
                Icon(Icons.star, null, tint = Color.White, modifier = Modifier.padding(top = 3.dp).size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(st.name, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Medium, maxLines = 2, lineHeight = 20.sp, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(end = 30.dp))
            }
            // e.g. "Nightcore +2" (vibe + how many extras), short enough to sit beside the tick
            Text(listOfNotNull(st.sound.vibe.ifEmpty { null }, st.sound.extras.count.takeIf { it > 0 }?.let { "+$it" }).joinToString(" ")
                    .let { if (st.sound.vibe.isEmpty() && st.sound.extras.count > 0) "${st.sound.extras.count} extras" else it }.ifEmpty { "Your style" },
                color = Color.White.copy(alpha = .85f), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(end = if (on) 30.dp else 10.dp))
        }
        // Visible delete button (no long-press)
        Box(Modifier.align(Alignment.TopEnd).offset(x = 8.dp, y = (-14).dp).size(48.dp).clip(CircleShape).clickable(onClick = onDelete)
            .semantics { contentDescription = "Delete ${st.name}"; role = Role.Button }, contentAlignment = Alignment.Center) {
            Icon(Icons.close, null, tint = Color.White.copy(alpha = .8f), modifier = Modifier.size(16.dp))
        }
        if (on) {
            Box(Modifier.align(Alignment.BottomEnd).offset(x = 4.dp, y = 4.dp).padding(end = 10.dp).size(26.dp).clip(CircleShape).background(C.ink), contentAlignment = Alignment.Center) {
                Icon(Icons.check, "Chosen", tint = C.bg, modifier = Modifier.size(16.dp))
            }
        }
    }
}

@Composable
private fun SaveTile(enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier.fillMaxHeight().heightIn(min = 96.dp).clip(RoundedCornerShape(16.dp)).border(1.5.dp, if (enabled) C.onBd else C.line2, RoundedCornerShape(16.dp))
            .clickable(enabled = enabled, onClick = onClick).padding(14.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Icon(Icons.plus, null, tint = if (enabled) C.ink else C.ink3, modifier = Modifier.size(20.dp))
        Column {
            Text("Save this sound", color = if (enabled) C.ink else C.ink3, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            Text(if (enabled) "Use it on any song" else "Pick a vibe first", color = C.ink3, fontSize = 13.sp, maxLines = 1)
        }
    }
}

@Composable
private fun NameDialog(sound: Sound, styles: List<Style>, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var name by remember { mutableStateOf(sound.vibe.ifEmpty { "My sound" }.let { if (sound.extras.isEmpty) it else "$it mix" }) }
    val n = name.trim()
    val builtIn = Vibes.find(n) != null
    val taken = styles.any { it.name.equals(n, true) }
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = C.card, titleContentColor = C.ink, textContentColor = C.ink2,
        shape = RoundedCornerShape(20.dp), title = { Text("Save this sound", fontSize = 20.sp, fontWeight = FontWeight.Medium) },
        text = {
            Column {
                OutlinedTextField(
                    value = name, onValueChange = { name = it.take(30) }, singleLine = true, shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(focusedTextColor = C.ink, unfocusedTextColor = C.ink, focusedBorderColor = C.onBd,
                        unfocusedBorderColor = C.line2, focusedContainerColor = C.field, unfocusedContainerColor = C.field, cursorColor = C.accent),
                )
                Text(when {
                    builtIn -> "That's the name of a built-in vibe. Try another name."
                    taken -> "Replaces your style with this name."
                    else -> "It shows up under Mine."
                }, color = if (builtIn) C.danger else C.ink3, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
            }
        },
        confirmButton = { TextButton(onClick = { onSave(n) }, enabled = n.isNotEmpty() && !builtIn) { Text("Save", color = if (n.isNotEmpty() && !builtIn) C.accent else C.ink3) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = C.ink) } },
    )
}

/** "More": Quick adjust sliders + Room / Movement / Made for, like the Mac app. Stacks on top of any vibe. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MoreSection(e: Extras, open: Boolean, songs: List<Song>, partMs: Long, onToggle: () -> Unit, onChange: (Extras) -> Unit) {
    Column(Modifier.padding(horizontal = 20.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(C.card)) {
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onToggle).padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("More", color = C.ink, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                Text(if (e.isEmpty) "Tone, punch, room, movement…" else "${e.count} on", color = if (e.isEmpty) C.ink3 else C.okInk, fontSize = 13.sp)
            }
            Icon(Icons.chevron, if (open) "Close" else "Open", tint = C.ink2,
                modifier = Modifier.size(20.dp).rotate(if (open) 90f else 0f))
        }
        if (!open) return@Column
        Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Quick adjust", color = C.ink2, fontSize = 13.sp)
            ExtraSlider("Tone", e.tone, -5f..5f, "darker", "brighter", signed = true) { onChange(e.copy(tone = it)) }
            ExtraSlider("Punch", e.punch, 0f..10f, "soft", "hits hard") { onChange(e.copy(punch = it)) }
            ExtraSlider("Space", e.space, 0f..10f, "dry", "huge") { onChange(e.copy(space = it)) }
            ExtraSlider("Width", e.width, -5f..5f, "narrow", "wide", signed = true) { onChange(e.copy(width = it)) }
            Choices("Room", Extras.rooms, e.room) { onChange(e.copy(room = it)) }
            Choices("Movement", Extras.moves, e.move) { onChange(e.copy(move = it)) }
            Choices("Made for", Extras.devices, e.device) { onChange(e.copy(device = it)) }
            Choices("Start", Extras.starts, e.start) { onChange(e.copy(start = it)) }
            Choices("Ending", Extras.ends, e.end) { onChange(e.copy(end = it)) }
            if (e.start.isNotEmpty() || e.end.isNotEmpty()) Text("Replaces the fade from step 1 on that side.", color = C.ink2, fontSize = 12.sp, lineHeight = 16.sp, modifier = Modifier.padding(top = 6.dp))
            MixLayer(e, songs, partMs, onChange)
            if (!e.isEmpty) TextButton(onClick = { onChange(Extras()) }, modifier = Modifier.padding(top = 4.dp)) {
                Text("Reset all of these", color = C.ink, fontSize = 14.sp)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ExtraSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, low: String, high: String,
                        signed: Boolean = false, step: Float = 0.5f, home: Float = 0f, fmt: ((Float) -> String)? = null,
                        onDone: (Float) -> Unit) {
    var v by remember(value) { mutableFloatStateOf(value) }
    fun snap(x: Float) = (x / step).roundToInt() * step
    val atHome = abs(snap(v) - home) < step / 2
    Column(Modifier.padding(top = 6.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(label, color = C.ink, fontSize = 15.sp, modifier = Modifier.weight(1f))
            val q = snap(v)
            val txt = fmt?.invoke(q) ?: if (q == 0f) "0" else (if (signed && q > 0) "+" else "") + (if (q % 1f == 0f) "%.0f" else "%.1f").format(q)
            // Tap the number to put it back to its starting value
            Text(txt, color = if (atHome) C.ink3 else C.ink, fontSize = 14.sp,
                modifier = Modifier.minimumInteractiveComponentSize().clip(RoundedCornerShape(8.dp)).clickable(enabled = !atHome) { v = home; onDone(home) }.padding(horizontal = 10.dp, vertical = 8.dp))
        }
        val steps = (((range.endInclusive - range.start) / step).toInt() - 1).coerceIn(0, 200)
        Slider(
            value = v.coerceIn(range), onValueChange = { v = it }, valueRange = range, steps = steps, onValueChangeFinished = { onDone(snap(v).coerceIn(range)) },
            modifier = Modifier.height(32.dp),
            thumb = { Box(Modifier.size(20.dp).clip(CircleShape).background(if (atHome) C.ink2 else C.accent)) },
            track = { st ->
                SliderDefaults.Track(
                    sliderState = st, modifier = Modifier.height(4.dp), drawStopIndicator = null, thumbTrackGapSize = 0.dp, drawTick = { _, _ -> },
                    colors = SliderDefaults.colors(activeTrackColor = if (signed) C.raised else C.accent, inactiveTrackColor = C.raised),
                )
            },
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(low, color = C.ink2, fontSize = 12.sp); Text(high, color = C.ink2, fontSize = 12.sp)
        }
    }
}

/** Mix layer: one of your other songs played on top (from where, placed where, how loud). */
@Composable
private fun MixLayer(e: Extras, songs: List<Song>, partMs: Long, onChange: (Extras) -> Unit) {
    Text("Mix layer", color = C.ink2, fontSize = 13.sp, modifier = Modifier.padding(top = 14.dp, bottom = 2.dp))
    Text("Play another of your songs on top, like a beat under a voice.", color = C.ink2, fontSize = 12.sp, lineHeight = 16.sp, modifier = Modifier.padding(bottom = 6.dp))
    val chosen = songs.firstOrNull { it.id == e.mixSong }
    var menu by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(
            onClick = { menu = true }, enabled = songs.isNotEmpty(), shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, if (chosen != null) C.onBd else C.line2), modifier = Modifier.fillMaxWidth().height(48.dp),
            colors = ButtonDefaults.outlinedButtonColors(containerColor = if (chosen != null) C.onBg else Color.Transparent, contentColor = C.ink, disabledContentColor = C.ink3),
        ) {
            Text(chosen?.title ?: if (songs.isEmpty()) "Add another song first" else "Song on top: none", fontSize = 14.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Icon(Icons.chevron, null, tint = C.ink2, modifier = Modifier.size(16.dp).rotate(90f))
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, containerColor = C.raised) {
            DropdownMenuItem(text = { Text("None", color = C.ink) }, onClick = { menu = false; onChange(e.copy(mixSong = "", mixFromMs = 0, mixAtMs = 0, mixDb = -6f)) })
            songs.forEach { s ->
                DropdownMenuItem(text = { Text(s.title, color = C.ink, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    onClick = { menu = false; onChange(e.copy(mixSong = s.id, mixFromMs = 0, mixAtMs = 0)) })
            }
        }
    }
    if (chosen != null) {
        val secs = { v: Float -> formatTime((v * 1000).toLong()) }
        ExtraSlider("Take it from", e.mixFromMs / 1000f, 0f..maxOf(1f, chosen.durationMs / 1000f - 1), "start", "end",
            step = 1f, fmt = secs) { onChange(e.copy(mixFromMs = (it * 1000).toLong())) }
        ExtraSlider("Place it at", e.mixAtMs / 1000f, 0f..maxOf(1f, partMs / 1000f - 1), "start", "end",
            step = 1f, fmt = secs) { onChange(e.copy(mixAtMs = (it * 1000).toLong())) }
        ExtraSlider("Its volume", e.mixDb, -30f..6f, "quiet", "loud", step = 1f, home = -6f,
            fmt = { v -> (if (v > 0) "+" else "") + "%.0f dB".format(v) }) { onChange(e.copy(mixDb = it)) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Choices(label: String, items: List<Pair<String, String>>, on: String, onPick: (String) -> Unit) {
    Text(label, color = C.ink2, fontSize = 13.sp, modifier = Modifier.padding(top = 14.dp, bottom = 6.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(0.dp)) {
        items.forEach { (id, name) ->
            val sel = id == on
            Row(
                Modifier.minimumInteractiveComponentSize().height(40.dp).clip(RoundedCornerShape(20.dp)).background(if (sel) C.onBg else Color.Transparent)
                    .border(1.dp, if (sel) C.onBd else C.line2, RoundedCornerShape(20.dp))
                    .clickable { onPick(if (sel) "" else id) }.padding(horizontal = 14.dp),   // second tap = off
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (sel) { Icon(Icons.check, null, tint = C.ink, modifier = Modifier.size(14.dp)); Spacer(Modifier.width(6.dp)) }
                Text(name, color = C.ink, fontSize = 14.sp, fontWeight = if (sel) FontWeight.Medium else FontWeight.Normal)
            }
        }
    }
}

@Composable
private fun Wide(label: String, modifier: Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick, enabled = enabled, modifier = modifier.height(48.dp), shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, C.line2),
        colors = ButtonDefaults.outlinedButtonColors(containerColor = C.card, contentColor = C.ink, disabledContainerColor = C.bg, disabledContentColor = C.ink3),
    ) { Text(label, fontSize = 15.sp) }
}

/**
 * Plays the preview from memory. [dry] = plain part, [wet] = with the sound (null = plain).
 * Switching [original] while playing jumps to the same spot (by progress) in the other one, so holding Play compares them.
 */
class PreviewPlayer {
    @Volatile var dry: Exporter.Pcm? = null
    @Volatile var wet: Exporter.Pcm? = null
    @Volatile var original = false
    @Volatile private var running = false
    private var thread: Thread? = null
    var onEnd: (() -> Unit)? = null
    private val main = Handler(Looper.getMainLooper())
    val isPlaying get() = running

    fun play() {
        stop()
        val d = dry ?: return
        running = true
        thread = Thread {
            val minBuf = AudioTrack.getMinBufferSize(d.rate, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_FLOAT)
            val track = AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                .setAudioFormat(AudioFormat.Builder().setSampleRate(d.rate).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).setEncoding(AudioFormat.ENCODING_PCM_FLOAT).build())
                .setBufferSizeInBytes(maxOf(minBuf, 8192 * 4)).setTransferMode(AudioTrack.MODE_STREAM).build()
            var frac = 0.0
            var finished = false
            try {
                track.play()
                while (running) {
                    val src = (if (original) null else wet) ?: dry ?: break
                    val n = src.data.size / 2
                    val pos = (frac * n).toInt()
                    if (pos >= n) { finished = true; break }
                    val cnt = minOf(1024, n - pos)
                    track.write(src.data, pos * 2, cnt * 2, AudioTrack.WRITE_BLOCKING)
                    frac += cnt.toDouble() / n
                }
                if (finished) Thread.sleep(150)
            } catch (e: Exception) {
                Log.w("Toneshop", "preview play", e)
            } finally {
                runCatching { track.pause(); track.flush(); track.stop() }
                track.release()
            }
            if (finished && running) { running = false; main.post { onEnd?.invoke() } }
        }.apply { start() }
    }

    fun stop() {
        running = false
        thread?.join(500)
        thread = null
    }

    fun release() { stop(); onEnd = null }
}
