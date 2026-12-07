package app.familytv.recording

import androidx.media3.common.Player
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Plays a recording from where its viewer stopped, and remembers the spot every 15 s and when playback closes. */
class RecordingResume(
    private val player: Player,
    private val store: Recordings,
    private val id: String,
    scope: CoroutineScope,
) : Player.Listener {
    private var seeked = false
    private val ticker: Job

    init {
        player.addListener(this)
        ticker = scope.launch { while (isActive) { delay(15_000); if (player.isPlaying) save() } }
    }

    override fun onPlaybackStateChanged(state: Int) {
        if (state != Player.STATE_READY || seeked) return
        seeked = true
        val at = store.get(id)?.positionMs?.let { RecordingRules.resumeAt(it, player.duration.takeIf { d -> d > 0 } ?: 0) } ?: return
        player.seekTo(at)
    }

    fun save() {
        if (!seeked) return
        val duration = player.duration.takeIf { it > 0 } ?: 0
        store.update(id) { it.copy(positionMs = RecordingRules.savedPosition(player.currentPosition, duration)) }
    }

    fun close() {
        save()
        ticker.cancel()
        player.removeListener(this)
    }
}
