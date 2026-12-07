package app.familytv.reminders

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import app.familytv.R
import app.familytv.app
import app.familytv.ui.MainActivity
import app.familytv.user.Reminder
import app.familytv.user.ReminderRules

/**
 * The background side of reminders. One inexact alarm ([AlarmManager.setWindow], so no exact-alarm
 * permission) is kept aimed at the next reminder; when the app is closed it posts a notification whose tap opens
 * the app on that channel. While a screen of the app is open, [ReminderWatcher] shows the banner instead.
 */
object ReminderAlarms {
    const val ACTION_FIRE = "app.familytv.reminders.FIRE"
    const val EXTRA_SOURCE = "reminder.source"
    const val EXTRA_CATEGORY = "reminder.category"
    const val EXTRA_STREAM = "reminder.stream"
    private const val CHANNEL = "reminders"
    private const val ALARM_CODE = 7101

    /** Aims the alarm at the next reminder that hasn't spoken up yet, or clears it when none is waiting. Safe to call any time. */
    fun arm(ctx: Context) {
        val app = ctx.applicationContext.app
        val alarms = ctx.getSystemService(AlarmManager::class.java) ?: return
        val pending = fireIntent(ctx)
        val at = ReminderRules.nextAlarm(app.reminders.all(), System.currentTimeMillis(), app.reminders.shown())
        if (at == null) alarms.cancel(pending) else runCatching { alarms.setWindow(AlarmManager.RTC_WAKEUP, at, ReminderRules.WINDOW_MS, pending) }
    }

    private fun fireIntent(ctx: Context) = PendingIntent.getBroadcast(
        ctx, ALARM_CODE, Intent(ctx, ReminderReceiver::class.java).setAction(ACTION_FIRE),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    /** The alarm went off: with the app closed, a notification for each reminder that is due; then the next alarm. */
    fun fired(ctx: Context) {
        val app = ctx.applicationContext.app
        if (app.visible) app.reminderWatcher.check() else {
            ReminderRules.due(app.reminders.all(), System.currentTimeMillis(), app.reminders.shown()).forEach { r ->
                if (app.reminders.claim(r.id)) notify(ctx, r)
            }
        }
        arm(ctx)
    }

    private fun allowed(ctx: Context) = Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun notify(ctx: Context, r: Reminder) {
        if (!allowed(ctx)) return
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "Programme reminders", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "When a programme you asked to be reminded of is about to start"
            })
        }
        val open = PendingIntent.getActivity(
            ctx, r.id.hashCode(),
            Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                .putExtra(EXTRA_SOURCE, r.sourceId).putExtra(EXTRA_CATEGORY, r.categoryId).putExtra(EXTRA_STREAM, r.streamId),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val note = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_notify)
            .setContentTitle(headline(r))
            .setContentText("Open to watch it")
            .setContentIntent(open)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
        runCatching { nm.notify(r.id.hashCode(), note) }
    }

    /** "News starts in 2 min on CBC". */
    fun headline(r: Reminder) = "${r.title} starts in ${ReminderRules.LEAD_MS / 60_000} min on ${r.channel}"
}

/** The alarm. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == ReminderAlarms.ACTION_FIRE) ReminderAlarms.fired(context)
    }
}

/** After a restart or an update the alarm is gone: aim it again. */
class ReminderBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) ReminderAlarms.arm(context)
    }
}
