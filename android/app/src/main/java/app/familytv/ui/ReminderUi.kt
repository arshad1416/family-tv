package app.familytv.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import app.familytv.FamilyTvApp
import app.familytv.app
import app.familytv.data.ChannelEntity
import app.familytv.data.displayName
import app.familytv.reminders.ReminderAlarms
import app.familytv.sync.NewEpisodes
import app.familytv.user.Reminder
import app.familytv.user.ReminderRules
import kotlinx.coroutines.launch

/** The ids ([Reminder.id]) of the reminders set, again after each change: what the guide marks with a bell. */
@Composable
internal fun rememberReminderIds(): Set<String> {
    // Previews and tests that host a bare Application have no reminders to mark.
    val reminders = (LocalContext.current.applicationContext as? FamilyTvApp)?.reminders ?: return emptySet()
    val tick by reminders.changes.collectAsState()
    return remember(tick) { reminders.all().mapTo(HashSet()) { it.id } }
}

/** [ChannelEntity]'s reminder id for a programme starting at [start]. */
internal fun reminderId(ch: ChannelEntity, start: Long) = "${ch.sourceId}/${ch.streamId}/$start"

/**
 * "Remind me", or "Cancel reminder" where one is set already, for the programme [title] on [ch] from [start] to [stop].
 * Setting one tells the viewer when it will speak up; cancelling and setting both re-aim the background alarm.
 */
internal fun reminderAction(ctx: Context, ch: ChannelEntity, epgId: String, title: String, start: Long, stop: Long): Pair<String, () -> Unit> {
    val app = ctx.app
    fun say(text: String) = app.scope.launch { toast(ctx, text) }
    if (app.reminders.has(ch.sourceId, ch.streamId, start)) {
        return "🔔  Cancel reminder" to { app.reminders.cancel(reminderId(ch, start)); ReminderAlarms.arm(ctx); say("Reminder cancelled") }
    }
    return "🔔  Remind me" to {
        val added = app.reminders.add(
            Reminder(ch.sourceId, ch.categoryId, ch.streamId, epgId, ch.displayName, title, start, stop, app.viewers.current()?.id.orEmpty()),
        )
        ReminderAlarms.arm(ctx)
        if (added) {
            say("You'll be reminded ${ReminderRules.LEAD_MS / 60_000} minutes before it starts")
            // Android 13+ asks once to be allowed to notify, for when the app is closed at the time.
            generateSequence(ctx) { (it as? ContextWrapper)?.baseContext }.firstOrNull { it is Activity }?.let { NewEpisodes.askOnce(it as Activity) }
        } else say("Couldn't set that reminder: it has started, is set already, or there are $MAX_REMINDERS")
    }
}

private const val MAX_REMINDERS = ReminderRules.MAX

/** Settings: the reminders still ahead, each with a button that cancels it. */
@Composable
internal fun UpcomingRemindersPanel() {
    val ctx = LocalContext.current
    val reminders = ctx.app.reminders
    val tick by reminders.changes.collectAsState()
    val list = remember(tick) { reminders.all() }
    val now = System.currentTimeMillis()
    Panel {
        Text("Upcoming reminders", fontSize = 20.sp, fontWeight = FontWeight.Bold)
        if (list.isEmpty()) {
            Text("None yet. Hold OK on a programme in the guide, or open one from search, and choose Remind me.", fontSize = 14.sp, color = Tv.Muted)
        } else {
            Text("Cancel one by selecting it. A reminder shows 2 minutes before the programme starts; it never changes channel by itself.", fontSize = 14.sp, color = Tv.Muted)
            list.forEach { r ->
                TvButton("${r.title} · ${r.channel} · ${whenText(r.start, now)}", { reminders.cancel(r.id); ReminderAlarms.arm(ctx) })
            }
        }
    }
}
