package io.github.pratyushiitbombay.toneshop

import android.content.Intent
import android.media.MediaPlayer
import android.net.Uri
import android.provider.Settings
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Step 3: what the tone is for, its name, Save. */
@Composable
fun SaveScreen(song: Song, lib: Library, part: Part, sound: Sound, onBack: () -> Unit, onSaved: (Saved) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var use by remember { mutableStateOf(Use.Ringtone) }
    var name by remember { mutableStateOf(Tones.suggestedName(song, Use.Ringtone)) }
    var nameEdited by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var askPermission by remember { mutableStateOf(false) }

    fun run(u: Use, setIt: Boolean = true) {
        busy = true; error = null
        scope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { Tones.save(ctx, lib, song, part, sound, name.trim().ifEmpty { song.title }, u, setIt) } }
            busy = false
            r.onSuccess(onSaved).onFailure {
                Log.w("Toneshop", "save failed", it)
                error = (it as? Exporter.ExportError)?.message ?: "Couldn't save the tone. Try again, or pick a different part."
            }
        }
    }
    val settings = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (Tones.canSet(ctx)) run(use) else askPermission = true
    }
    var contactsBlocked by remember { mutableStateOf(false) }
    val contactsPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        if (res.values.all { it }) run(Use.Contact)
        else {
            val act = ctx as? android.app.Activity
            // Asked before and refused for good: Android won't show its question again, so offer the settings page.
            contactsBlocked = act != null && ContactTones.perms.none { act.shouldShowRequestPermissionRationale(it) }
            error = "Toneshop needs your contacts to give one person their own ringtone. Or pick Ringtone to use it for all calls."
        }
    }
    fun save() {
        when {
            use == Use.Contact && !ContactTones.allowed(ctx) -> { error = null; contactsPerm.launch(ContactTones.perms) }
            use.ringtoneType != null && !Tones.canSet(ctx) -> askPermission = true
            else -> run(use)
        }
    }

    // While the tone is being made, Back waits (leaving would drop the result half-way).
    androidx.activity.compose.BackHandler(enabled = busy) {}

    Column(Modifier.fillMaxSize()) {
        val lenS = minOf((part.lenMs / Fx.of(sound).speed).toLong(), use.maxMs ?: Long.MAX_VALUE) / 1000
        val sub = "$lenS s from ${formatTime(part.startMs)}" + (if (sound.plain) "" else " · ${sound.label}")
        StepHeader(song.title, sub, step = 3, onBack = { if (!busy) onBack() })
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
            Text("Step 3 of 3", color = C.ink2, fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp))
            Text("Use it as", color = C.ink, fontSize = 26.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(16.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Use.entries.forEach { u ->
                    val on = u == use
                    OutlinedButton(
                        onClick = {
                            use = u
                            if (!nameEdited) name = Tones.suggestedName(song, u)
                        },
                        shape = RoundedCornerShape(14.dp), border = BorderStroke(1.dp, if (on) C.onBd else C.line),
                        colors = ButtonDefaults.outlinedButtonColors(containerColor = if (on) C.onBg else C.card, contentColor = C.ink),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp),
                    ) {
                        Box(
                            Modifier.size(22.dp).border(2.dp, if (on) C.ink else C.ink3, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) { if (on) Box(Modifier.size(10.dp).clip(CircleShape).background(C.ink)) }
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(u.title, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                            Text(u.sub, fontSize = 13.sp, color = C.ink2)
                        }
                    }
                }
            }
            Text("Name", color = C.ink2, fontSize = 14.sp, modifier = Modifier.padding(top = 18.dp, bottom = 6.dp))
            OutlinedTextField(
                value = name, onValueChange = { name = it.replace(Regex("[/\\\\:*?\"<>|]"), ""); nameEdited = true },
                singleLine = true, shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = C.ink, unfocusedTextColor = C.ink,
                    focusedContainerColor = C.field, unfocusedContainerColor = C.field,
                    focusedBorderColor = C.onBd, unfocusedBorderColor = C.line2, cursorColor = C.accent,
                ),
                modifier = Modifier.fillMaxWidth(),
            )
            error?.let { Text(it, color = C.danger, fontSize = 14.sp, modifier = Modifier.padding(top = 12.dp)) }
            if (contactsBlocked && use == Use.Contact) {
                TextButton(onClick = {
                    ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + ctx.packageName)))
                }) { Text("Open Toneshop's settings", color = C.accent) }
            }
            Spacer(Modifier.height(24.dp))
        }
        Column(Modifier.navigationBarsPadding().padding(start = 20.dp, end = 20.dp, bottom = 20.dp, top = 8.dp)) {
            Button(
                onClick = { save() }, enabled = !busy, shape = RoundedCornerShape(28.dp),
                colors = ButtonDefaults.buttonColors(containerColor = C.accent, contentColor = C.accentInk,
                    disabledContainerColor = C.raised, disabledContentColor = C.ink2),
                modifier = Modifier.fillMaxWidth().height(56.dp),
            ) {
                if (busy) {
                    CircularProgressIndicator(Modifier.size(18.dp), color = C.accent, strokeWidth = 2.dp)
                    Spacer(Modifier.width(10.dp))
                    Text("Making your tone…", fontSize = 16.sp)
                } else Text(use.button, fontSize = 16.sp, fontWeight = FontWeight.Medium)
            }
        }
    }

    if (askPermission) {
        AlertDialog(
            onDismissRequest = { askPermission = false },
            containerColor = C.card, titleContentColor = C.ink, textContentColor = C.ink2, shape = RoundedCornerShape(20.dp),
            title = { Text("One-time permission", fontSize = 20.sp, fontWeight = FontWeight.Medium) },
            text = {
                Column {
                    Text("To set your ${use.title.lowercase()}, Toneshop needs \"Modify system settings\". It only changes your sounds.")
                    Text("Turn on the switch, then press Back.", modifier = Modifier.padding(top = 8.dp))
                    // Two ways out that aren't "Open the setting"
                    Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(onClick = { askPermission = false; run(use, setIt = false) }, contentPadding = PaddingValues(horizontal = 0.dp)) {
                            Text("Save without setting it", color = C.ink)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    askPermission = false
                    settings.launch(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:" + ctx.packageName)))
                }) { Text("Open the setting", color = C.accent) }
            },
            dismissButton = { TextButton(onClick = { askPermission = false }) { Text("Not now", color = C.ink) } },
        )
    }
}

/** After saving: confirmation, Play, Undo (puts the old sound back; tap again to use the new one). */
@Composable
fun DoneScreen(saved: Saved, onTones: () -> Unit, onAnother: () -> Unit) {
    val ctx = LocalContext.current
    var undone by remember { mutableStateOf(false) }
    // Ringtone for one contact: who, and what they had before (null = the normal ringtone)
    var contact by remember { mutableStateOf<Uri?>(null) }
    var contactName by remember { mutableStateOf<String?>(null) }
    var contactPrev by remember { mutableStateOf<String?>(null) }
    var contactError by remember { mutableStateOf<String?>(null) }
    val pickContact = rememberLauncherForActivityResult(ActivityResultContracts.PickContact()) { c ->
        if (c == null) return@rememberLauncherForActivityResult
        val info = ContactTones.info(ctx, c)
        runCatching { ContactTones.set(ctx, c, saved.uri.toString()) }
            .onSuccess { contact = c; contactName = info?.first ?: "This contact"; contactPrev = info?.second; undone = false; contactError = null }
            .onFailure { Log.w("Toneshop", "contact ringtone", it); contactError = "Couldn't change that contact's ringtone. Try another contact." }
    }
    val isContact = saved.use == Use.Contact
    LaunchedEffect(Unit) { if (isContact) pickContact.launch(null) }
    val player = remember(saved.uri) { MediaPlayer() }
    var playing by remember { mutableStateOf(false) }
    DisposableEffect(saved.uri) { onDispose { player.release() } }

    fun togglePlay() {
        if (playing) { player.stop(); playing = false; return }
        try {
            player.reset(); player.setDataSource(ctx, saved.uri); player.prepare(); player.start(); playing = true
            player.setOnCompletionListener { playing = false }
        } catch (e: Exception) {
            Log.w("Toneshop", "play saved", e)
            android.widget.Toast.makeText(ctx, "Couldn't play the tone.", android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    val sets = (saved.use.ringtoneType != null && saved.isSet) || (isContact && contact != null)
    val notSetYet = saved.use.ringtoneType != null && !saved.isSet
    val who = contactName ?: ""
    val headline = when {
        isContact && contact == null -> "Saved. Who gets it?"
        isContact && undone -> "${possessive(who)} old ringtone is back"
        isContact -> "It's ${possessive(who)} ringtone now"
        !sets -> "Saved"
        undone -> "Back to your old sound"
        saved.use == Use.Ringtone -> "It's your ringtone now"
        saved.use == Use.Notification -> "It's your notification sound now"
        else -> "It's your alarm sound now"
    }
    val line = when {
        isContact && contact == null -> "Pick the contact who gets ${saved.name}."
        isContact && undone -> "${saved.name} is still saved, ready for later."
        isContact -> "${saved.name} plays when $who calls."
        notSetYet -> "${saved.name} is in your phone's ${saved.use.short} list. Pick it in Settings › Sound, or in My tones."
        !sets -> "${saved.name} is in Music › Toneshop."
        undone -> "${saved.name} is still saved, ready for later."
        saved.use == Use.Ringtone -> "${saved.name} plays when someone calls."
        saved.use == Use.Notification -> "${saved.name} plays for apps that use the default sound. Some apps, like WhatsApp, pick their own."
        else -> "New alarms use ${saved.name}. For an alarm you already have, pick it in your Clock app."
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.height(64.dp))
        Box(Modifier.size(88.dp).clip(CircleShape).background(C.ok.copy(alpha = .18f)), contentAlignment = Alignment.Center) {
            Icon(Icons.check, null, tint = C.okInk, modifier = Modifier.size(44.dp))
        }
        Text(headline, color = C.ink, fontSize = 26.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 20.dp))
        Text(line, color = C.ink2, fontSize = 15.sp, lineHeight = 21.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp))
        Row(Modifier.padding(top = 20.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Pill(if (playing) "Stop" else "Play", if (playing) Icons.pause else Icons.play) { togglePlay() }
            Pill(null, Icons.share, "Share") {
                val send = Intent(Intent.ACTION_SEND).setType("audio/mp4").putExtra(Intent.EXTRA_STREAM, saved.uri)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                ctx.startActivity(shareChooser(ctx, send, "Share the tone"))
            }
        }
        if (isContact && contact == null) {
            Pill("Pick a contact", null, modifier = Modifier.padding(top = 10.dp)) { pickContact.launch(null) }
        }
        contactError?.let { Text(it, color = C.danger, fontSize = 14.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 10.dp)) }
        if (sets) {
            Pill(if (undone) "Use the new one again" else "Undo, use the old one", null, modifier = Modifier.padding(top = 10.dp)) {
                runCatching {
                    val c = contact
                    if (isContact && c != null) ContactTones.set(ctx, c, if (undone) saved.uri.toString() else contactPrev)
                    else Tones.set(ctx, saved.use, if (undone) saved.uri else saved.previous)
                    undone = !undone
                }.onFailure {
                    Log.w("Toneshop", "undo", it)
                    android.widget.Toast.makeText(ctx, "Couldn't change the sound back.", android.widget.Toast.LENGTH_SHORT).show()
                }
            }
        }
        Spacer(Modifier.weight(1f))
        TextButton(onClick = onTones, modifier = Modifier.padding(bottom = 4.dp).heightIn(min = 48.dp)) {
            Text("See it in My tones", color = C.ink, fontSize = 15.sp)
        }
        Button(
            onClick = onAnother, shape = RoundedCornerShape(28.dp),
            colors = ButtonDefaults.buttonColors(containerColor = C.accent, contentColor = C.accentInk),
            modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 20.dp).height(56.dp),
        ) { Text("Make another", fontSize = 16.sp, fontWeight = FontWeight.Medium) }
    }
}

@Composable
private fun Pill(label: String?, icon: androidx.compose.ui.graphics.vector.ImageVector?, desc: String? = null,
                 modifier: Modifier = Modifier, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick, modifier = modifier.height(48.dp), shape = RoundedCornerShape(24.dp),
        border = BorderStroke(1.dp, C.line2),
        colors = ButtonDefaults.outlinedButtonColors(containerColor = C.card, contentColor = C.ink),
        contentPadding = PaddingValues(horizontal = 20.dp),
    ) {
        icon?.let { Icon(it, desc, Modifier.size(16.dp)) }
        if (icon != null && label != null) Spacer(Modifier.width(8.dp))
        label?.let { Text(it, fontSize = 15.sp) }
    }
}
