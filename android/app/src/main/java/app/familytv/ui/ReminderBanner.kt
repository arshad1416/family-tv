package app.familytv.ui

import android.view.KeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import app.familytv.app
import app.familytv.reminders.ReminderAlarms
import app.familytv.reminders.ReminderWatcher

/**
 * "News starts in 2 min on CBC" with Switch and Dismiss, over any screen of the app (the player included).
 * It never switches by itself. With the remote, Left and Right move between the buttons, OK presses the one
 * lit (Dismiss to begin with), and Back dismisses ([onReminderKey]).
 */
@Composable
internal fun ReminderBanner() {
    val ctx = LocalContext.current
    val watcher = ctx.app.reminderWatcher
    val alert by watcher.alert.collectAsState()
    val onSwitch by watcher.onSwitch.collectAsState()
    val r = alert ?: return
    Box(Modifier.fillMaxWidth().padding(top = 24.dp, start = 24.dp, end = 24.dp), contentAlignment = Alignment.TopCenter) {
        Row(
            Modifier.widthIn(max = 760.dp).background(Tv.Raised, Tv.Shape).padding(horizontal = 24.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(ReminderAlarms.headline(r), Modifier.weight(1f, fill = false), fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            BannerButton("Switch", onSwitch) { watcher.switch(ctx) }
            BannerButton("Dismiss", !onSwitch) { watcher.dismiss() }
        }
    }
}

@Composable
private fun BannerButton(label: String, lit: Boolean, onClick: () -> Unit) {
    Text(
        label, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = if (lit) Tv.Bg else Tv.Text,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(if (lit) Tv.Text else Tv.Panel).clickable(onClick = onClick).padding(horizontal = 18.dp, vertical = 8.dp),
    )
}

/**
 * Keys while the banner is up: Left and Right move between its buttons, OK presses the lit one, Back dismisses.
 * Those keys go to the banner (both the press and the release); every other key goes on to the screen as usual.
 */
internal fun onReminderKey(ctx: android.content.Context, event: KeyEvent): Boolean {
    val watcher: ReminderWatcher = ctx.app.reminderWatcher
    if (watcher.alert.value == null) return false
    val down = event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0
    return when (event.keyCode) {
        KeyEvent.KEYCODE_DPAD_LEFT -> { if (down) watcher.onSwitch.value = true; true }
        KeyEvent.KEYCODE_DPAD_RIGHT -> { if (down) watcher.onSwitch.value = false; true }
        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
            if (down) { if (watcher.onSwitch.value) watcher.switch(ctx) else watcher.dismiss() }
            true
        }
        KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ESCAPE -> { if (down) watcher.dismiss(); true }
        else -> false
    }
}
