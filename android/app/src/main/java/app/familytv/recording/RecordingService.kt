package app.familytv.recording

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import app.familytv.R
import app.familytv.app
import app.familytv.core.Http
import app.familytv.iptv.Streams
import app.familytv.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date
import java.util.concurrent.TimeUnit

/**
 * Records one channel to a file in `filesDir/recordings`, in a foreground service of its own so it goes on with
 * the app closed. The line allows one stream, so one recording runs at a time and the app plays nothing else
 * while it does. A scheduled recording starts here from [RecordingAlarms].
 */
class RecordingService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    private var engine: RecordingEngine? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val id = intent?.getStringExtra(EXTRA_ID)
        when (intent?.action) {
            ACTION_STOP -> if (engine != null) engine?.cancel() else if (job?.isActive != true) stopSelf()
            else -> {
                val rec = id?.let { applicationContext.app.recordings.get(it) }
                // Every start call must go foreground, or Android stops the service with an error.
                foreground(rec)
                if (rec == null || job?.isActive == true) { if (job?.isActive != true) quit() } else begin(rec.id)
            }
        }
        return START_NOT_STICKY
    }

    private fun begin(id: String) {
        job = scope.launch {
            val app = applicationContext.app
            val store = app.recordings
            try {
                record(id)
            } catch (e: Exception) {
                store.update(id) { it.copy(state = RecordingRules.FAILED, note = "Could not record: ${e.message ?: e.javaClass.simpleName}") }
            } finally {
                engine = null
                quit()
            }
        }
    }

    private suspend fun record(id: String) {
        val app = applicationContext.app
        val store = app.recordings
        val rec = store.get(id) ?: return
        val now = System.currentTimeMillis()
        fun fail(why: String) = store.update(id) { it.copy(state = RecordingRules.FAILED, note = why) }
        if (rec.stop <= now) return fail("The TV was off when it was due.")
        if (!RecordingRules.canStart(store.freeBytes())) return fail("Not started: less than 2 GB free.")
        val profile = app.portal.cachedConfig?.profile?.let(app.viewers::apply) ?: return fail("Not started: this TV isn't signed in.")
        val channel = app.db.catalog().channel(rec.sourceId, rec.streamId) ?: return fail("Not started: that channel is gone from the list.")
        val url = Streams(app.db, profile).live(channel) ?: return fail("Not started: no stream address for ${rec.channel}.")
        val name = rec.file ?: RecordingRules.unique(RecordingRules.fileName(rec.channel, rec.title, rec.start), store.takenNames())
        store.update(id) { it.copy(state = RecordingRules.RECORDING, file = name, note = null) }
        val client = Http.client.newBuilder().readTimeout(20, TimeUnit.SECONDS).build()
        val engine = RecordingEngine(client, free = { store.freeBytes() }, report = { bytes, note ->
            store.update(id) { it.copy(bytes = bytes, note = note ?: it.note) }
        }).also { this.engine = it }
        val file = java.io.File(store.dir, name)
        val result = engine.run(url, file, rec.stop)
        if (result.abort) {
            file.delete()
            store.update(id) { it.copy(state = RecordingRules.FAILED, file = null, bytes = 0, note = result.note ?: "Nothing was recorded.") }
        } else {
            store.update(id) { it.copy(state = RecordingRules.DONE, bytes = file.length(), note = result.note) }
        }
    }

    private fun quit() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun foreground(rec: Recording?) {
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "Recording", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Shown while a channel is being recorded"
            })
        }
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        ServiceCompat.startForeground(this, NOTE_ID, note(rec), type)
    }

    private fun note(rec: Recording?): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, RecordingService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val until = rec?.let { DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(it.stop)) }
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notify)
            .setContentTitle(if (rec == null) "Recording" else "Recording ${rec.title.ifBlank { rec.channel }}")
            .setContentText(if (rec == null) "Family TV" else "${rec.channel} · until $until")
            .setContentIntent(open)
            .addAction(0, "Stop", stop)
            .setOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()
    }

    override fun onDestroy() {
        engine?.cancel()
        job?.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_STOP = "app.familytv.recording.STOP"
        const val EXTRA_ID = "recording.id"
        private const val CHANNEL = "recording"
        private const val NOTE_ID = 7201

        /** Starts recording [id] (it must already be in the store). */
        fun start(ctx: Context, id: String) =
            ContextCompat.startForegroundService(ctx, Intent(ctx, RecordingService::class.java).putExtra(EXTRA_ID, id))

        /** Ends the running recording, keeping what was written. */
        fun stop(ctx: Context) {
            runCatching { ctx.startService(Intent(ctx, RecordingService::class.java).setAction(ACTION_STOP)) }
        }
    }
}
