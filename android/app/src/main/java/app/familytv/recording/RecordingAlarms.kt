package app.familytv.recording

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.familytv.app
import app.familytv.ui.MainActivity

/**
 * Starts scheduled recordings. One alarm is kept aimed at the next one with [AlarmManager.setAlarmClock], which
 * needs no permission and may start the service while the app is closed. The TV must be on (or awake) then.
 */
object RecordingAlarms {
    const val ACTION_FIRE = "app.familytv.recording.FIRE"
    private const val CODE = 7202

    /** Aims the alarm at the next scheduled recording, or clears it. Safe to call any time. */
    fun arm(ctx: Context) {
        val app = ctx.applicationContext.app
        val alarms = ctx.getSystemService(AlarmManager::class.java) ?: return
        app.recordings.expireMissed()
        val pending = fire(ctx)
        val next = app.recordings.scheduled().firstOrNull()
        if (next == null) { alarms.cancel(pending); return }
        val show = PendingIntent.getActivity(ctx, CODE, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        runCatching { alarms.setAlarmClock(AlarmManager.AlarmClockInfo(maxOf(next.start, System.currentTimeMillis() + 2_000), show), pending) }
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
            app.recordings.scheduled().firstOrNull { it.start <= now + 5_000 && it.stop > now }?.let { RecordingService.start(ctx, it.id) }
        }
        arm(ctx)
    }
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
