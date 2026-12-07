package app.familytv.recording

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import app.familytv.R
import app.familytv.app
import app.familytv.ui.MainActivity

/**
 * Starts scheduled recordings. One alarm is kept aimed at the next one with [AlarmManager.setAlarmClock], which
 * needs no permission and may start the service while the app is closed. The TV must be on (or awake) then.
 */
object RecordingAlarms {
    const val ACTION_FIRE = "app.familytv.recording.FIRE"
    private const val CODE = 7202

    /** Whether this TV lets the app set a timed alarm. False on Android 12+ when the viewer has switched that access off. */
    fun canSchedule(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < 31 || ctx.getSystemService(AlarmManager::class.java)?.canScheduleExactAlarms() == true

    /** The system screen where the viewer allows timed alarms (the app's own settings where there is none). */
    fun allowIntent(ctx: Context): Intent {
        val uri = Uri.parse("package:${ctx.packageName}")
        val ask = if (Build.VERSION.SDK_INT >= 31) Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, uri) else null
        val pm = ctx.packageManager
        return (if (ask != null && ask.resolveActivity(pm) != null) ask else Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, uri))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    /** Aims the alarm at the next scheduled recording, or clears it. Safe to call any time. */
    fun arm(ctx: Context) {
        val app = ctx.applicationContext.app
        val alarms = ctx.getSystemService(AlarmManager::class.java) ?: return
        app.recordings.expireMissed()
        val pending = fire(ctx)
        val next = app.recordings.scheduled().firstOrNull()
        if (next == null || !canSchedule(ctx)) { alarms.cancel(pending); return }
        val show = PendingIntent.getActivity(ctx, CODE, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        try {
            alarms.setAlarmClock(AlarmManager.AlarmClockInfo(maxOf(next.start, System.currentTimeMillis() + 2_000), show), pending)
        } catch (e: SecurityException) {
            // Access was taken away between the check and the call: the recording can't start, so say so.
            app.recordings.update(next.id) { it.copy(state = RecordingRules.FAILED, note = "This TV won't allow timed recordings.") }
        }
    }

    private fun fire(ctx: Context) = PendingIntent.getBroadcast(
        ctx, CODE, Intent(ctx, RecordingReceiver::class.java).setAction(ACTION_FIRE),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    /** The alarm went off: start whichever recording is due, then aim at the next. */
    fun fired(ctx: Context) {
        val app = ctx.applicationContext.app
        val now = System.currentTimeMillis()
        if (app.recordings.active() == null) {
            app.recordings.scheduled().firstOrNull { it.start <= now + 5_000 && it.stop > now }?.let { due ->
                // Android may refuse a foreground service start from the background (ForegroundServiceStartNotAllowedException, an IllegalStateException).
                try {
                    RecordingService.start(ctx, due.id)
                } catch (e: Exception) {
                    app.recordings.update(due.id) { it.copy(state = RecordingRules.FAILED, note = "Android would not let it start.") }
                    couldNotStart(ctx, due)
                }
            }
        }
        arm(ctx)
    }
}

/** "Recording couldn't start": the viewer asked for it, so say when it didn't happen. */
private fun couldNotStart(ctx: Context, r: Recording) {
    val allowed = Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    if (!allowed) return
    val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
    if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel("recording_alerts", "Recording problems", NotificationManager.IMPORTANCE_HIGH))
    val open = android.app.PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), android.app.PendingIntent.FLAG_IMMUTABLE)
    val note = NotificationCompat.Builder(ctx, "recording_alerts")
        .setSmallIcon(R.drawable.ic_notify)
        .setContentTitle("Recording couldn't start")
        .setContentText("${r.title.ifBlank { r.channel }} on ${r.channel}. Open Family TV to watch it live instead.")
        .setContentIntent(open).setAutoCancel(true).build()
    runCatching { nm.notify(r.id.hashCode(), note) }
}

class RecordingReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == RecordingAlarms.ACTION_FIRE) RecordingAlarms.fired(context)
    }
}

/** After a restart or an update the alarm is gone and any recording that was running is over: settle and aim again. */
class RecordingBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            context.applicationContext.app.recordings.settleInterrupted()
            RecordingAlarms.arm(context)
        }
    }
}
