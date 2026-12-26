package io.github.pratyushiitbombay.toneshop

import android.media.MediaPlayer
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.abs

const val MIN_PART_MS = 1_000L
const val MAX_PART_MS = 40_000L
val LENGTHS = listOf(5_000L, 15_000L, 30_000L, 40_000L)

/** Loudest stretch of [lenMs] in the outline: a quick "best part" guess (the Mac app's beat analysis comes later). */
fun bestStart(peaks: FloatArray, durationMs: Long, lenMs: Long): Long {
    val n = peaks.size
    val w = ((lenMs.toDouble() / durationMs) * n).toInt().coerceIn(1, n)
    var sum = 0f
    for (i in 0 until w) sum += peaks[i]
    var best = sum; var at = 0
    for (i in w until n) {
        sum += peaks[i] - peaks[i - w]
        if (sum > best) { best = sum; at = i - w + 1 }
    }
    return (at.toLong() * durationMs / n).coerceIn(0, maxOf(0, durationMs - lenMs))
}

/** Step 1: pick the part. Drag the box, pull its edges, tap outside it to move it there. */
@Composable
fun PartScreen(song: Song, lib: Library, part: Part?, onPart: (Part) -> Unit, onBack: () -> Unit, onNext: () -> Unit) {
    val dur = song.durationMs
    var peaks by remember(song.id) { mutableStateOf<FloatArray?>(null) }
    var ready by remember(song.id) { mutableStateOf(false) }  // whole song read + best parts found (the outline fills in before that)
    var picks by remember(song.id) { mutableStateOf<Map<Long, List<Long>>>(emptyMap()) }  // catchiest starts per length, best first
    var outlined by remember(song.id) { mutableStateOf(false) }  // outline complete, best part still being worked out
    val chosen by rememberUpdatedState(part)
    LaunchedEffect(song.id) {
        val r = withContext(Dispatchers.Default) {
            Waveform.analyse(lib.file(song), lib.peaksFile(song), lib.bestFile(song), dur, LENGTHS, onProgress = { so -> peaks = so }, onOutline = { full -> peaks = full; outlined = true })
        }
        peaks = r.peaks; picks = r.best; ready = true
        // Pick the best part, unless the box was already moved while the song was being read
        if (chosen == null) {
            val len = minOf(30_000L, dur)
            onPart(Part(r.best[len]?.firstOrNull() ?: bestStart(r.peaks, dur, len), len, true))
        }
    }
    val cur = part ?: Part(0, minOf(30_000L, dur), true)

    // A file the waveform can read but Android's player refuses: no crash, Play just says so
    val player = remember(song.id) { MediaPlayer() }
    val canPlay = remember(song.id) { runCatching { player.setDataSource(lib.file(song).path); player.prepare() }.isSuccess }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var playing by remember { mutableStateOf(false) }
    var posMs by remember { mutableLongStateOf(cur.startMs) }
    DisposableEffect(song.id) { onDispose { player.release() } }
    val partNow by rememberUpdatedState(cur)
    LaunchedEffect(playing) {
        while (playing) {
            val p = partNow
            val pos = player.currentPosition.toLong()
            // end of the part (or of the song, when the part ends there): stop and go back to its start
            if (pos >= p.endMs || pos < p.startMs - 300 || !player.isPlaying) {
                player.pause(); player.seekTo(p.startMs.toInt()); posMs = p.startMs; playing = false; break
            }
            posMs = pos
            val g = if (p.fade) Exporter.fadeGain(pos - p.startMs, p.lenMs) else 1f
            player.setVolume(g, g)
            delay(33)
        }
    }
    fun play() {
        if (!canPlay) { android.widget.Toast.makeText(ctx, "Can't play this song here, but you can still make the tone.", android.widget.Toast.LENGTH_SHORT).show(); return }
        player.seekTo(partNow.startMs.toInt()); posMs = partNow.startMs; player.start(); playing = true
    }
    fun stop() { if (canPlay) player.pause(); playing = false }
    fun change(p: Part) { onPart(p); if (!playing) posMs = p.startMs }

    Column(Modifier.fillMaxSize()) {
        StepHeader(song.title, formatTime(dur), step = 1, onBack = onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            Column(Modifier.padding(horizontal = 20.dp).padding(top = 10.dp)) {
                Text("Step 1 of 3", color = C.ink2, fontSize = 13.sp)
                Text("Pick the part", color = C.ink, fontSize = 26.sp, fontWeight = FontWeight.Medium)
                Text("Drag the orange box, or pull its edges.", color = C.ink2, fontSize = 15.sp, modifier = Modifier.padding(top = 6.dp))
            }

            Box(
                Modifier.padding(horizontal = 20.dp).padding(top = 24.dp).fillMaxWidth().height(180.dp)
                    .clip(RoundedCornerShape(16.dp)).background(C.deep),
                contentAlignment = Alignment.Center,
            ) {
                val p = peaks
                if (p == null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(18.dp), color = C.accent, strokeWidth = 2.dp)
                        Spacer(Modifier.width(10.dp))
                        Text("Reading the song…", color = C.ink2, fontSize = 15.sp)
                    }
                } else {
                    PartBox(p, dur, cur, posMs, playing, onChange = { change(it) }, onDragEnd = { if (playing) play() })
                    if (!ready) Row(Modifier.align(Alignment.TopEnd).padding(8.dp).clip(RoundedCornerShape(10.dp)).background(C.deep.copy(alpha = .92f))
                        .padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(12.dp), color = C.ink2, strokeWidth = 1.5.dp)
                        Spacer(Modifier.width(6.dp))
                        Text(if (outlined) "Finding the best part…" else "Reading the song…", color = C.ink2, fontSize = 13.sp)
                    }
                }
            }
            Row(Modifier.padding(horizontal = 20.dp).padding(top = 10.dp).fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                val num = TextStyle(fontFeatureSettings = "tnum", fontSize = 14.sp)
                Text(formatTenths(cur.startMs), color = C.ink2, style = num)
                Text("%.1f s".format(cur.lenMs / 1000f), color = C.accent, style = num)
                Text(formatTenths(cur.endMs), color = C.ink2, style = num)
            }

            Column(Modifier.padding(horizontal = 20.dp).padding(top = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Length", color = C.ink2, fontSize = 14.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LENGTHS.forEach { len ->
                        val on = abs(cur.lenMs - len) < 50
                        Chip("${len / 1000} s", on, len <= dur, Modifier.weight(1f)) {
                            val start = cur.startMs.coerceAtMost(maxOf(0, dur - len))
                            change(cur.copy(startMs = start, lenMs = minOf(len, dur)))
                        }
                    }
                }
                // Catchy parts for this length (Mac app's analysis); pressing again goes to the next one
                val options = picks[cur.lenMs].orEmpty()
                val showing = options.indexOfFirst { abs(it - cur.startMs) < 300 }
                OutlinedButton(
                    onClick = {
                        val next = options.getOrNull(if (showing < 0) 0 else (showing + 1) % options.size)
                        peaks?.let { change(cur.copy(startMs = next ?: bestStart(it, dur, cur.lenMs))) }
                    },
                    enabled = ready,
                    shape = RoundedCornerShape(14.dp), border = BorderStroke(1.dp, C.line2),
                    colors = ButtonDefaults.outlinedButtonColors(containerColor = C.card, contentColor = C.ink),
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp).height(52.dp),
                ) {
                    Icon(Icons.star, null, tint = C.accent, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(if (showing >= 0 && options.size > 1) "Next best part (${(showing + 1) % options.size + 1} of ${options.size})" else "Find the best part", fontSize = 16.sp)
                }
                Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Fade in and out", color = C.ink, fontSize = 16.sp, modifier = Modifier.weight(1f))
                    Switch(
                        checked = cur.fade, onCheckedChange = { change(cur.copy(fade = it)) },
                        colors = SwitchDefaults.colors(checkedTrackColor = C.accent, checkedThumbColor = C.accentInk,
                            uncheckedTrackColor = C.raised, uncheckedThumbColor = C.ink3, uncheckedBorderColor = C.line2),
                    )
                }
            }
        }
        BottomBar(
            playing = playing, onPlay = { if (playing) stop() else play() },
            summary = "${"%.0f".format(cur.lenMs / 1000f)} s part\nfrom ${formatTime(cur.startMs)}",
            next = "Next", nextEnabled = part != null, onNext = { stop(); onNext() },
        )
    }
}

@Composable
private fun PartBox(peaks: FloatArray, dur: Long, part: Part, posMs: Long, playing: Boolean, onChange: (Part) -> Unit, onDragEnd: () -> Unit) {
    val latest by rememberUpdatedState(part)
    Canvas(
        Modifier.fillMaxSize().padding(horizontal = 14.dp)
            .pointerInput(dur) {
                detectTapGestures { o ->   // tap outside the box: move the box so it starts there
                    val ms = (o.x / size.width * dur).toLong()
                    val p = latest
                    if (ms < p.startMs || ms > p.endMs) onChange(p.copy(startMs = ms.coerceIn(0, dur - p.lenMs)))
                }
            }
            .pointerInput(dur) {
                var mode = 0 // 1 left edge, 2 right edge, 3 move
                var startPart = latest
                var dragX = 0f
                val grab = 28.dp.toPx()
                detectDragGestures(
                    onDragStart = { o ->
                        val p = latest; startPart = p; dragX = 0f
                        val l = p.startMs.toFloat() / dur * size.width
                        val r = p.endMs.toFloat() / dur * size.width
                        mode = when {
                            abs(o.x - l) <= grab && abs(o.x - l) <= abs(o.x - r) -> 1
                            abs(o.x - r) <= grab -> 2
                            else -> 3
                        }
                    },
                    onDragEnd = onDragEnd,
                    onDrag = { ch, d ->
                        ch.consume()
                        dragX += d.x
                        val dms = (dragX / size.width * dur).toLong()
                        val s = startPart
                        onChange(when (mode) {
                            1 -> {
                                val st = (s.startMs + dms).coerceIn(maxOf(0, s.endMs - MAX_PART_MS), s.endMs - MIN_PART_MS)
                                s.copy(startMs = st, lenMs = s.endMs - st)
                            }
                            2 -> s.copy(lenMs = (s.lenMs + dms).coerceIn(MIN_PART_MS, minOf(MAX_PART_MS, dur - s.startMs)))
                            else -> s.copy(startMs = (s.startMs + dms).coerceIn(0, dur - s.lenMs))
                        })
                    },
                )
            },
    ) {
        val gap = 2.dp.toPx()
        val n = (size.width / 5.5.dp.toPx()).toInt().coerceAtLeast(20)
        val bw = (size.width - gap * (n - 1)) / n
        val l = part.startMs.toFloat() / dur * size.width
        val r = part.endMs.toFloat() / dur * size.width
        for (i in 0 until n) {
            val from = i * peaks.size / n
            val to = maxOf(from + 1, (i + 1) * peaks.size / n)
            var v = 0f
            for (k in from until to) v = maxOf(v, peaks[k])
            val h = maxOf(3.dp.toPx(), v * size.height * 0.8f)
            val x = i * (bw + gap)
            val inside = x + bw / 2 in l..r
            drawRoundRect(if (inside) C.waveSel else C.wave, Offset(x, (size.height - h) / 2), Size(bw, h), CornerRadius(bw / 2))
        }
        // the box
        drawRoundRect(C.accent.copy(alpha = .10f), Offset(l, 0f), Size(r - l, size.height), CornerRadius(10.dp.toPx()))
        drawRoundRect(C.accent, Offset(l, 1.dp.toPx()), Size(r - l, size.height - 2.dp.toPx()), CornerRadius(10.dp.toPx()), style = Stroke(2.dp.toPx()))
        // edge handles
        val hw = 20.dp.toPx(); val hh = 44.dp.toPx()
        listOf(l, r).forEach { x ->
            drawRoundRect(C.accent, Offset(x - hw / 2, (size.height - hh) / 2), Size(hw, hh), CornerRadius(hw / 2))
            drawLine(C.accentInk, Offset(x, size.height / 2 - 9.dp.toPx()), Offset(x, size.height / 2 + 9.dp.toPx()), 2.dp.toPx())
        }
        if (playing) {
            val hx = posMs.toFloat() / dur * size.width
            drawLine(C.ink, Offset(hx, 0f), Offset(hx, size.height), 2.dp.toPx())
        }
    }
}

@Composable
fun Chip(label: String, on: Boolean, enabled: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick, enabled = enabled, modifier = modifier.height(44.dp),
        shape = RoundedCornerShape(22.dp), contentPadding = PaddingValues(0.dp),
        border = BorderStroke(1.dp, if (on) C.onBd else C.line2),
        colors = ButtonDefaults.outlinedButtonColors(containerColor = if (on) C.onBg else C.bg, contentColor = C.ink, disabledContentColor = C.ink3),
    ) { Text(label, fontSize = 15.sp, fontWeight = if (on) FontWeight.Medium else FontWeight.Normal) }
}

@Composable
fun StepHeader(title: String, sub: String, step: Int, steps: Int = 3, onBack: () -> Unit) {
    Row(Modifier.padding(start = 4.dp, end = 12.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) { Icon(Icons.back, "Back", tint = C.ink, modifier = Modifier.size(22.dp)) }
        Column(Modifier.weight(1f)) {
            Text(title, color = C.ink, fontSize = 17.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(sub, color = C.ink3, fontSize = 13.sp)
        }
    }
    Row(Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        repeat(steps) { i -> Box(Modifier.weight(1f).height(4.dp).clip(RoundedCornerShape(2.dp)).background(if (i < step) C.accent else C.line2)) }
    }
    Spacer(Modifier.height(10.dp))   // a little room between the step bar and what scrolls under it
}

@Composable
fun BottomBar(playing: Boolean, onPlay: () -> Unit, summary: String, next: String, nextEnabled: Boolean, onNext: () -> Unit) {
    HorizontalDivider(color = C.line)
    Row(
        Modifier.fillMaxWidth().background(C.deep).navigationBarsPadding().padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 18.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        FilledIconButton(
            onClick = onPlay, modifier = Modifier.size(56.dp), shape = CircleShape,
            colors = IconButtonDefaults.filledIconButtonColors(containerColor = C.raised, contentColor = C.ink),
        ) { Icon(if (playing) Icons.pause else Icons.play, if (playing) "Stop" else "Play the part", Modifier.size(22.dp)) }
        Text(summary, color = C.ink2, fontSize = 14.sp, lineHeight = 18.sp, modifier = Modifier.weight(1f))
        Button(
            onClick = onNext, enabled = nextEnabled, shape = RoundedCornerShape(28.dp), modifier = Modifier.height(56.dp),
            colors = ButtonDefaults.buttonColors(containerColor = C.accent, contentColor = C.accentInk,
                disabledContainerColor = C.raised, disabledContentColor = C.ink3),
        ) { Text(next, fontSize = 16.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(horizontal = 8.dp)) }
    }
}

fun formatTenths(ms: Long): String {
    val s = ms / 1000
    return "%d:%02d.%d".format(s / 60, s % 60, (ms % 1000) / 100)
}
