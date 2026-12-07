package app.familytv.ui

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.ContextWrapper
import app.familytv.app
import app.familytv.data.ChannelEntity
import app.familytv.data.displayName
import app.familytv.recording.Recording
import app.familytv.recording.RecordingAlarms
import app.familytv.recording.RecordingRules
import app.familytv.recording.RecordingService
import kotlinx.coroutines.launch

/** The line allows one stream, so this is said wherever a recording is asked for. */
internal const val LINE_WARNING = "Recording uses your line, so you can't watch anything else until it ends."

internal fun Context.activity(): Activity? = generateSequence(this) { (it as? ContextWrapper)?.baseContext }.firstOrNull { it is Activity } as Activity?

/**
 * The record choices for a programme on [ch]: "Record" (and "Cancel recording" once set) for one that hasn't
 * started, "Record now" for the one on air. [start] and [stop] are the programme's times.
 */
internal fun recordActions(ctx: Context, ch: ChannelEntity, title: String, start: Long, stop: Long, now: Long = System.currentTimeMillis()): List<Pair<String, () -> Unit>> {
    val app = ctx.app
    if (start > now) {
        val id = RecordingRules.idFor(ch.sourceId, ch.streamId, RecordingRules.startFor(start, now))
        if (app.recordings.get(id)?.state == RecordingRules.SCHEDULED) {
            return listOf("⏺  Cancel recording" to {
                app.recordings.remove(id)
                RecordingAlarms.arm(ctx)
                app.scope.launch { toast(ctx, "Recording cancelled") }
            })
        }
        return listOf("⏺  Record" to { askRecord(ctx, ch, title, start, stop) })
    }
    return listOf("⏺  Record now (until it ends)" to { askRecord(ctx, ch, title, null, stop) })
}

/**
 * Asks before recording: what it records and until when, the free space, and that the line will be busy.
 * [start] null records now; [programmeStop] null with no guide data records for an hour. [beforeStart] runs
 * just before the recording opens its stream (the player lets go of its own first), [started] once it has begun.
 */
internal fun askRecord(
    ctx: Context, ch: ChannelEntity, title: String, start: Long?, programmeStop: Long?,
    beforeStart: () -> Unit = {}, started: () -> Unit = {},
) {
    val app = ctx.app
    val store = app.recordings
    val now = System.currentTimeMillis()
    val free = store.freeBytes()
    val what = title.ifBlank { ch.displayName }
    val activity = ctx.activity()
    fun say(text: String) = app.scope.launch { toast(ctx, text) }
    if (activity == null) return
    if (!RecordingRules.canStart(free)) {
        AlertDialog.Builder(activity).setTitle("Not enough space to record")
            .setMessage("Recording needs at least 2 GB free on this TV, and ${RecordingRules.sizeText(free)} is free. Delete a recording or something else first.")
            .setPositiveButton("OK", null).show()
        return
    }
    val scheduled = start != null && start > now
    if (scheduled && !RecordingAlarms.canSchedule(ctx)) {
        AlertDialog.Builder(activity).setTitle("This TV won't allow timed recordings")
            .setMessage("Family TV isn't allowed to set alarms on this TV, so a recording can't start by itself. You can allow it in the TV's settings, or record the programme with Record now when it starts.")
            .setNegativeButton("Not now", null)
            .setPositiveButton("Open settings") { _, _ -> runCatching { ctx.startActivity(RecordingAlarms.allowIntent(ctx)) } }.show()
        return
    }
    val from = if (scheduled) RecordingRules.startFor(start!!, now) else now
    val to = if (scheduled) RecordingRules.stopFor(programmeStop ?: (start!! + RecordingRules.NOW_DEFAULT_MS)) else RecordingRules.nowStop(now, programmeStop)
    if (!scheduled) store.active()?.let {
        say("Already recording ${it.title.ifBlank { it.channel }}. Stop it first.")
        return
    }
    val until = "until ${time(to)}"
    val message = buildString {
        append(if (scheduled) "${ch.displayName} · ${whenText(start!!, now)}, $until.\nStarts a minute early. The TV must be on then." else "${ch.displayName} $until${if (programmeStop == null) " (an hour, or stop it sooner)" else ""}.")
        append("\n\n").append("${RecordingRules.sizeText(free)} free. A recording of an hour is about 1 to 3 GB.")
        append("\n\n").append(LINE_WARNING)
    }
    AlertDialog.Builder(activity)
        .setTitle(if (scheduled) "Record $what later?" else "Record $what?")
        .setMessage(message)
        .setNegativeButton("Cancel", null)
        .setPositiveButton("Record") { _, _ ->
            val rec = Recording(
                id = RecordingRules.idFor(ch.sourceId, ch.streamId, from), sourceId = ch.sourceId, categoryId = ch.categoryId, streamId = ch.streamId,
                channel = ch.displayName, title = what, start = from, stop = to, state = RecordingRules.SCHEDULED,
            )
            val problem = store.add(rec)
            if (problem != null) { say(problem); return@setPositiveButton }
            if (scheduled) {
                RecordingAlarms.arm(ctx)
                say("Will record $what at ${time(from)}. The TV must be on.")
            } else {
                beforeStart()
                RecordingService.start(ctx, rec.id)
                say("Recording $what $until")
                started()
            }
        }.show()
}

/**
 * Playback needs the line, so while a recording runs it asks first. Runs [proceed] straight away when nothing
 * is recording; otherwise offers to stop the recording (it keeps what it has) and then runs it.
 */
internal fun whenLineFree(ctx: Context, proceed: () -> Unit) {
    val app = ctx.app
    val active = app.recordings.active()
    val activity = ctx.activity()
    if (active == null || activity == null) return proceed()
    AlertDialog.Builder(activity)
        .setTitle("Recording in progress")
        .setMessage("${active.title.ifBlank { active.channel }} is being recorded. $LINE_WARNING\n\nStop the recording to watch? What is recorded so far is kept.")
        .setNegativeButton("Keep recording", null)
        .setPositiveButton("Stop and watch") { _, _ ->
            RecordingService.stop(ctx)
            // Give the recording a moment to let go of the line before the player asks for it.
            app.scope.launch(kotlinx.coroutines.Dispatchers.Main) {
                var waited = 0
                while (app.recordings.active() != null && waited < 30) { kotlinx.coroutines.delay(100); waited++ }
                proceed()
            }
        }.show()
}
