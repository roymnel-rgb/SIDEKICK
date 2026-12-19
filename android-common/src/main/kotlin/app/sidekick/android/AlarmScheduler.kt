package app.sidekick.android

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import app.sidekick.core.Nagger
import java.time.ZonedDateTime

/**
 * Arms one exact alarm per active reminder. Alarms are LOCAL: they fire even with no network,
 * no phone nearby and no sync. Re-run after any change (Repo.mutate does this).
 */
object AlarmScheduler {
    const val ACTION_FIRE = "app.sidekick.FIRE"
    const val ACTION_INBOX = "app.sidekick.INBOX"
    private const val INBOX_ID = "__inbox__"

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("alarms", Context.MODE_PRIVATE)

    @Synchronized
    fun rescheduleAll(ctx: Context) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        val p = prefs(ctx)
        val old = p.getStringSet("armed", emptySet()) ?: emptySet()
        old.forEach { cancel(ctx, am, it) }

        val store = Repo.get(ctx)
        val now = ZonedDateTime.now()
        val armed = mutableSetOf<String>()
        for (r in store.active()) {
            val fire = r.fireAt() ?: continue
            val key = "${r.id}@${fire.toInstant().toEpochMilli()}"
            val at = if (fire.isAfter(now)) fire.toInstant().toEpochMilli()
            else p.getLong("next:$key", 0L).takeIf { it > 0 } ?: (System.currentTimeMillis() + 2_000)
            if (p.getInt("sent:$key", 0) > Nagger.MAX_NAGS) continue   // gave up; stays in the list
            arm(ctx, am, r.id, fire.toInstant().toEpochMilli(), maxOf(at, System.currentTimeMillis() + 1_000))
            armed += r.id
        }
        // Gentle hourly nudge while anything is waiting for a time.
        if (store.inbox().isNotEmpty()) {
            armInbox(ctx, am, System.currentTimeMillis() + 60 * 60 * 1000)
            armed += INBOX_ID
        }
        p.edit().putStringSet("armed", armed).apply()
    }

    /** Called by the receiver after an alert: remember the attempt and schedule the next nag. */
    fun recordAlert(ctx: Context, id: String, fireMs: Long) {
        val p = prefs(ctx)
        val key = "$id@$fireMs"
        val sent = p.getInt("sent:$key", 0) + 1
        val next = System.currentTimeMillis() + Nagger.delaySeconds(sent - 1) * 1000L
        p.edit().putInt("sent:$key", sent).putLong("next:$key", next).apply()
        if (sent <= Nagger.MAX_NAGS) arm(ctx, ctx.getSystemService(AlarmManager::class.java), id, fireMs, next)
    }

    private fun intent(ctx: Context, id: String, fireMs: Long): Intent =
        Intent(ctx, ReminderReceiver::class.java).setAction(ACTION_FIRE)
            .putExtra("id", id).putExtra("fireMs", fireMs)

    private fun pi(ctx: Context, id: String, i: Intent) = PendingIntent.getBroadcast(
        ctx, id.hashCode(), i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    private fun arm(ctx: Context, am: AlarmManager, id: String, fireMs: Long, atMs: Long) {
        val pending = pi(ctx, id, intent(ctx, id, fireMs))
        val exactOk = android.os.Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()
        if (exactOk) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, pending)
        else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, pending)   // inexact fallback
    }

    private fun armInbox(ctx: Context, am: AlarmManager, atMs: Long) {
        val i = Intent(ctx, ReminderReceiver::class.java).setAction(ACTION_INBOX)
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, pi(ctx, INBOX_ID, i))
    }

    private fun cancel(ctx: Context, am: AlarmManager, id: String) {
        val i = if (id == INBOX_ID) Intent(ctx, ReminderReceiver::class.java).setAction(ACTION_INBOX)
        else intent(ctx, id, 0)
        am.cancel(pi(ctx, id, i))
    }
}
