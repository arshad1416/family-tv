package app.familytv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * When an episode ends, the next one starts by itself after a countdown, unless Settings' Next
 * episode is off. After [STILL_WATCHING_AFTER] episodes in a row that nobody pressed anything to
 * start, it asks first, so a TV left on doesn't hold the line all night.
 */
object AutoNext {
    const val COUNTDOWN_S = 10
    const val STILL_WATCHING_AFTER = 3

    /** Whether the next episode starts by itself after [autoPlayed] episodes that already did. */
    fun countsDown(autoPlayed: Int) = autoPlayed < STILL_WATCHING_AFTER

    /** What the card says under the episode's name; [secondsLeft] is null while it waits to be asked. */
    fun hint(secondsLeft: Int?, touch: Boolean): String = when {
        secondsLeft == null -> if (touch) "Still watching?" else "Still watching? OK plays it, Back closes this."
        touch -> "Starts in $secondsLeft s"
        else -> "Starts in $secondsLeft s. OK plays it now, Back cancels."
    }
}

/** The episode offered at the end of the one playing; [secondsLeft] is null when it won't start by itself. */
data class UpNext(val title: String, val secondsLeft: Int?)

/** The "Next episode" card over the ended video. Remotes use OK and Back; touch screens get buttons. */
@Composable
fun UpNextCard(next: UpNext, onPlay: () -> Unit, onCancel: () -> Unit, modifier: Modifier = Modifier) {
    val touch = LocalFormFactor.current.touch
    Column(modifier.widthIn(max = 460.dp).background(Tv.Panel, Tv.Shape).padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Next episode", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Tv.Accent)
        Text(next.title, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Tv.Text, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(AutoNext.hint(next.secondsLeft, touch), fontSize = 15.sp, color = Tv.Muted)
        if (touch) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TvButton("Play now", onPlay)
            TvButton("Cancel", onCancel)
        }
    }
}
