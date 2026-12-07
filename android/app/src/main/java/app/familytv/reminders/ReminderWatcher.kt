package app.familytv.reminders

import android.content.Context
import android.content.ContextWrapper
import app.familytv.FamilyTvApp
import app.familytv.ui.PlayerActivity
import app.familytv.ui.playLive
import app.familytv.user.Reminder
import app.familytv.user.ReminderRules
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * The reminder banner's state: while a screen of the app is open, the clock is checked every few
 * seconds and a reminder that is about to start becomes [alert] ("News starts in 2 min on CBC", with Switch
 * and Dismiss). It hides itself after [ReminderRules.BANNER_MS], and nothing here ever switches the channel by itself.
 */
class ReminderWatcher(private val app: FamilyTvApp) {
    private val _alert = MutableStateFlow<Reminder?>(null)

    /** The reminder the banner shows now, or null. */
    val alert: StateFlow<Reminder?> = _alert

    /** Which banner button the remote has (Left and Right move it); Dismiss to begin with, so a stray OK never changes channel. */
    val onSwitch = MutableStateFlow(false)

    private var ticker: Job? = null
    private var hide: Job? = null

    /** A screen of the app opened (the first one starts the clock). */
    fun foreground() {
        if (ticker?.isActive == true) return
        ticker = app.scope.launch {
            while (true) {
                check()
                delay(TICK_MS)
            }
        }
    }

    /** The app went to the background: the alarm and notification take over. */
    fun background() {
        ticker?.cancel()
        ticker = null
        hide?.cancel()
        _alert.value = null
    }

    /** Shows the next reminder that is due, unless a banner is up already. */
    fun check() {
        if (_alert.value != null) return
        val due = ReminderRules.due(app.reminders.all(), System.currentTimeMillis(), app.reminders.shown()).firstOrNull() ?: return
        if (!app.reminders.claim(due.id)) return
        onSwitch.value = false
        _alert.value = due
        hide?.cancel()
        hide = app.scope.launch { delay(ReminderRules.BANNER_MS); if (_alert.value == due) _alert.value = null }
    }

    fun dismiss() {
        hide?.cancel()
        _alert.value = null
    }

    /** Switch: tunes the channel (the line has one stream, so what was playing stops), from wherever the viewer is. */
    fun switch(ctx: Context) {
        val r = _alert.value ?: return
        dismiss()
        playLive(ctx, r.sourceId, r.categoryId, 0, r.streamId)
        // From the player, the new player replaces this one.
        generateSequence(ctx) { (it as? ContextWrapper)?.baseContext }.firstOrNull { it is PlayerActivity }?.let { (it as PlayerActivity).finish() }
    }

    private companion object {
        const val TICK_MS = 10_000L
    }
}
