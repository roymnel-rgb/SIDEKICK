package app.sidekick.android

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import java.time.ZonedDateTime

/** Shows the alert (loud, vibrating) and arms the next nag. Ignores alarms already acknowledged elsewhere. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        ensureChannel(ctx)
        when (intent.action) {
            AlarmScheduler.ACTION_INBOX -> {
                val n = Repo.get(ctx).inbox().size
                if (n > 0) notify(ctx, "inbox".hashCode(), "$n reminder${if (n > 1) "s" else ""} need a time",
                    "Open Sidekick and say when.", null)
                AlarmScheduler.rescheduleAll(ctx)
            }
            AlarmScheduler.ACTION_FIRE -> {
                val id = intent.getStringExtra("id") ?: return
                val fireMs = intent.getLongExtra("fireMs", 0)
                val r = Repo.get(ctx).get(id) ?: return
                val fire = r.fireAt()
                // Done/snoozed/deleted on another device? Then this alarm is stale: stay quiet.
                if (r.status != app.sidekick.core.Reminder.Status.ACTIVE || fire == null ||
                    fire.toInstant().toEpochMilli() != fireMs || fire.isAfter(ZonedDateTime.now().plusSeconds(5))) {
                    AlarmScheduler.rescheduleAll(ctx)
                    return
                }
                notify(ctx, id.hashCode(), r.text, "Tap Done when finished", id)
                AlarmScheduler.recordAlert(ctx, id, fireMs)
            }
        }
    }

    private fun notify(ctx: Context, nid: Int, title: String, body: String, id: String?) {
        val b = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle(title).setContentText(body)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setOngoing(id != null)            // can't be swiped away by accident; use Done
            .setOnlyAlertOnce(false)
        if (id != null) {
            b.addAction(0, "Done", action(ctx, id, ActionReceiver.DONE))
            b.addAction(0, "10 min", action(ctx, id, ActionReceiver.SNOOZE))
        }
        ctx.getSystemService(NotificationManager::class.java).notify(nid, b.build())
    }

    private fun action(ctx: Context, id: String, what: String): PendingIntent =
        PendingIntent.getBroadcast(ctx, (id + what).hashCode(),
            Intent(ctx, ActionReceiver::class.java).setAction(what).putExtra("id", id),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    companion object {
        const val CHANNEL = "reminders"
        fun ensureChannel(ctx: Context) {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(CHANNEL) != null) return
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "Reminders", NotificationManager.IMPORTANCE_HIGH).apply {
                enableVibration(true)
                vibrationPattern = longArrayOf(0, 400, 200, 400, 200, 800)
                description = "Alerts that repeat until you mark them done"
            })
        }
    }
}

/** Re-arms every alarm after a reboot, app update, or clock/timezone change. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) = AlarmScheduler.rescheduleAll(ctx)
}
