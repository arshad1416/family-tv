package app.familytv.ui

import android.app.AlertDialog
import android.content.Context
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import app.familytv.app
import app.familytv.recording.Recording
import app.familytv.recording.RecordingAlarms
import app.familytv.recording.RecordingRules
import app.familytv.recording.RecordingService
import app.familytv.trakt.PlaybackTracker
import kotlinx.coroutines.launch

/** The recordings, kept current as they change. */
@Composable
internal fun rememberRecordings(): List<Recording> {
    val store = LocalContext.current.app.recordings
    val tick by store.changes.collectAsState()
    return remember(tick) { store.all() }
}

/** The second line of a recording: when, how big, and where it is up to. */
internal fun recordingLine(r: Recording, now: Long = System.currentTimeMillis()): String = when (r.state) {
    RecordingRules.SCHEDULED -> "Starts ${whenText(r.start, now)} · ${r.channel}"
    RecordingRules.RECORDING -> r.note ?: "Recording · ${RecordingRules.sizeText(r.bytes)}"
    RecordingRules.DONE -> listOfNotNull(
        "${whenText(r.start, now)} · ${r.channel}", RecordingRules.sizeText(r.bytes),
        RecordingRules.resumeAt(r.positionMs, 0)?.let { "at ${PlaybackTracker.clock(it)}" },
    ).joinToString(" · ")
    else -> r.note ?: "Did not record"
}

/** Plays a finished recording from where the viewer stopped (or from the start when [fromStart]). */
internal fun playRecording(ctx: Context, r: Recording, fromStart: Boolean = false) {
    val app = ctx.app
    val file = app.recordings.file(r)
    if (file == null || !file.exists()) return run { app.scope.launch { toast(ctx, "That recording's file is gone.") }; app.recordings.remove(r.id) }
    if (fromStart) app.recordings.update(r.id) { it.copy(positionMs = 0) }
    playFile(ctx, Uri.fromFile(file).toString(), r.title.ifBlank { r.channel }, r.id)
}

/** Asks first, then deletes the recording and its file. */
internal fun confirmDelete(ctx: Context, r: Recording) {
    val activity = ctx.activity() ?: return
    AlertDialog.Builder(activity).setTitle("Delete this recording?")
        .setMessage("${r.title.ifBlank { r.channel }} (${RecordingRules.sizeText(r.bytes)}) will be deleted from this TV.")
        .setNegativeButton("Keep", null)
        .setPositiveButton("Delete") { _, _ -> ctx.app.recordings.remove(r.id); RecordingAlarms.arm(ctx) }.show()
}

/** Asks first, then ends the recording that is running, keeping what it has. */
internal fun confirmStop(ctx: Context) {
    val activity = ctx.activity() ?: return
    AlertDialog.Builder(activity).setTitle("Stop recording?")
        .setMessage("What has been recorded so far is kept.")
        .setNegativeButton("Keep recording", null)
        .setPositiveButton("Stop") { _, _ -> RecordingService.stop(ctx) }.show()
}

/** What OK does on a recording's card or pill. */
internal fun openRecording(ctx: Context, menus: ItemMenus, r: Recording) {
    val name = r.title.ifBlank { r.channel }
    menus.open = when (r.state) {
        RecordingRules.DONE -> ItemMenu(name, listOfNotNull(
            (if (RecordingRules.resumeAt(r.positionMs, 0) != null) "▶  Resume" else "▶  Play") to { playRecording(ctx, r) },
            ("↺  Play from the start" to { playRecording(ctx, r, fromStart = true) }).takeIf { r.positionMs > 0 },
            "🗑  Delete…" to { confirmDelete(ctx, r) },
        ))
        RecordingRules.RECORDING -> ItemMenu(name, listOf("⏹  Stop recording…" to { confirmStop(ctx) }))
        RecordingRules.SCHEDULED -> ItemMenu(name, listOf("⏺  Cancel recording" to { ctx.app.recordings.remove(r.id); RecordingAlarms.arm(ctx) }))
        else -> ItemMenu(name, listOf("🗑  Remove" to { ctx.app.recordings.remove(r.id) }))
    }
}

/** The recordings shelf on Home: running and coming first, then finished, newest first. */
@Composable
internal fun RecordingsShelf(recordings: List<Recording>) {
    val ctx = LocalContext.current
    val menus = LocalItemMenus.current
    Shelf("Recordings") {
        items(recordings, key = { it.id }) { r ->
            FocusBox(onClick = { if (r.state == RecordingRules.DONE) playRecording(ctx, r) else openRecording(ctx, menus, r) },
                onLongClick = { openRecording(ctx, menus, r) }, modifier = Modifier.widthIn(min = 280.dp, max = 280.dp).height(112.dp), scale = 1.04f) { focused ->
                Column(Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.Center) {
                    Text(r.title.ifBlank { r.channel }, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(recordingLine(r), fontSize = 13.sp, color = if (focused) Tv.Text else Tv.Muted, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                }
            }
        }
    }
}

/** The recordings on Live TV, a row of pills above the lists (like "Recently watched"). */
@Composable
internal fun RecordingsStrip() {
    val ctx = LocalContext.current
    val menus = LocalItemMenus.current
    val list = rememberRecordings().filter { it.state != RecordingRules.FAILED }.sortedWith(compareBy({ it.state == RecordingRules.DONE }, { -it.start }))
    if (list.isEmpty()) return
    Row(verticalAlignment = Alignment.CenterVertically) {
        GlassLabel("Recordings", Modifier.widthIn(min = 200.gx, max = 200.gx))
        LazyRow(Modifier.focusRestorer(), horizontalArrangement = Arrangement.spacedBy(10.gx), contentPadding = PaddingValues(horizontal = 6.gx, vertical = 6.gx)) {
            items(list, key = { it.id }) { r ->
                val mark = when (r.state) { RecordingRules.RECORDING -> "⏺ "; RecordingRules.SCHEDULED -> "⏰ "; else -> "▶ " }
                GlassPill(mark + r.title.ifBlank { r.channel }, { if (r.state == RecordingRules.DONE) playRecording(ctx, r) else openRecording(ctx, menus, r) },
                    Modifier.widthIn(max = 300.gx), fill = Glass.Raised, border = true, fontSize = 15.gsp, padH = 14.gx, padV = 6.gx)
            }
        }
    }
}

private fun Modifier.widthIn(min = 200.gx, max = 200.gx): Modifier = this.then(Modifier.widthIn(min = 200.gx, max = 200.gx))

/** Settings: the space recordings use, each recording (select to delete or cancel), and Delete all. */
@Composable
internal fun RecordingsPanel() {
    val ctx = LocalContext.current
    val store = ctx.app.recordings
    val list = rememberRecordings()
    val total = remember(list) { store.totalBytes() }
    Panel {
        Text("Recordings", fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Text("${RecordingRules.sizeText(total)} used · ${RecordingRules.sizeText(store.freeBytes())} free on this TV. Recording stops, and won't start, with under 2 GB free.", fontSize = 14.sp, color = Tv.Muted)
        if (list.isEmpty()) {
            Text("None yet. Open Options in the player, or hold OK on a programme in the guide, and choose Record.", fontSize = 14.sp, color = Tv.Muted)
        } else {
            list.forEach { r ->
                TvButton("${r.title.ifBlank { r.channel }} · ${recordingLine(r)}", {
                    when (r.state) {
                        RecordingRules.RECORDING -> confirmStop(ctx)
                        RecordingRules.SCHEDULED -> { store.remove(r.id); RecordingAlarms.arm(ctx) }
                        else -> confirmDelete(ctx, r)
                    }
                })
            }
            if (list.any { it.state == RecordingRules.DONE || it.state == RecordingRules.FAILED }) TvButton("Delete all recordings…", {
                val activity = ctx.activity() ?: return@TvButton
                AlertDialog.Builder(activity).setTitle("Delete all recordings?")
                    .setMessage("Every finished recording (${RecordingRules.sizeText(total)}) will be deleted from this TV. Recordings that are running or coming up stay.")
                    .setNegativeButton("Keep", null).setPositiveButton("Delete all") { _, _ -> store.deleteAll() }.show()
            })
        }
    }
}
