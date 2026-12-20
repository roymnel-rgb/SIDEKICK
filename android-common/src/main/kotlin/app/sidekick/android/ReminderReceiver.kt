package app.sidekick.android

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat

/** Shows alerts for everything that is due and arms the next wake-up. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        when (intent.action) {
            AlarmScheduler.ACTION_INBOX -> {
                ensureChannel(ctx)
                val n = Repo.get(ctx).inbox().size
                if (n > 0) notify(ctx, "inbox".hashCode(), "$n reminder${if (n > 1) "s" else ""} need a time",
                    "Open Sidekick and say when.", null)
                AlarmScheduler.inboxAlerted(ctx)
                AlarmScheduler.rescheduleAll(ctx)
            }
            else -> handleTick(ctx)
        }
    }

    companion object {
        const val CHANNEL = "reminders"
        private const val MAX_INDIVIDUAL = 5   // Android drops notifications past ~50, so a big backlog is summarised

        /** Alert for everything due now, then arm the next wake. Also used as a safety net by the 15-minute job. */
        fun handleTick(ctx: Context) {
            ensureChannel(ctx)
            val due = AlarmScheduler.collectDue(ctx)
            for (r in due.take(MAX_INDIVIDUAL)) notify(ctx, r.id.hashCode(), r.text, "Tap Done when finished", r.id)
            if (due.size > MAX_INDIVIDUAL) {
                val more = due.size - MAX_INDIVIDUAL
                notify(ctx, "overdue".hashCode(), "$more more reminders are due", "Open Sidekick to see them.", null)
            }
            AlarmScheduler.rescheduleAll(ctx)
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
