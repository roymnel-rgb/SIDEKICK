package app.sidekick.android

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import app.sidekick.core.AlertPlanner
import app.sidekick.core.Reminder

/**
 * Arms ONE exact alarm: the earliest thing that is pending (a reminder time or a nag).
 * Android allows only ~500 alarms per app, so one alarm per reminder cannot work for thousands of
 * reminders. When the alarm fires, ReminderReceiver alerts for everything due and re-arms the next one.
 * Alarms are LOCAL: they fire with no network, no phone nearby and no sync.
 */
object AlarmScheduler {
    const val ACTION_TICK = "app.sidekick.TICK"
    const val ACTION_INBOX = "app.sidekick.INBOX"
    private const val HOUR_MS = 60 * 60 * 1000L

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("alarms", Context.MODE_PRIVATE)

    /** Alert memory (how many alerts / when the next nag) kept per reminder-and-due-time. */
    private class PrefState(private val p: SharedPreferences) : AlertPlanner.State {
        private val ed = p.edit()
        override fun sent(key: String): Int = p.getInt("sent:$key", 0)
        override fun next(key: String): Long = p.getLong("next:$key", 0L)
        override fun put(key: String, sent: Int, nextMs: Long) {
            ed.putInt("sent:$key", sent).putLong("next:$key", nextMs)
        }
        fun forgetAllExcept(live: Set<String>) {
            for (k in p.all.keys.toList()) {
                if (k.startsWith("sent:") || k.startsWith("next:")) if (k.substring(5) !in live) ed.remove(k)
            }
        }
        fun flush() = ed.apply()
    }

    /** Everything due right now (first alerts and nags). Records them so they are not repeated too soon. */
    @Synchronized
    fun collectDue(ctx: Context): List<Reminder> {
        val st = PrefState(prefs(ctx))
        val due = AlertPlanner.due(Repo.get(ctx).active(), st, System.currentTimeMillis())
        st.flush()
        return due
    }

    /** Arm the single wake-up alarm (and the hourly inbox nudge). Safe and cheap to call any time. */
    @Synchronized
    fun rescheduleAll(ctx: Context) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        val p = prefs(ctx)
        val store = Repo.get(ctx)
        val active = store.active()
        val nowMs = System.currentTimeMillis()

        val st = PrefState(p)
        st.forgetAllExcept(AlertPlanner.liveKeys(active))
        st.flush()

        val wake = AlertPlanner.nextWake(active, st, nowMs)
        if (wake == Long.MAX_VALUE) am.cancel(tickIntent(ctx))
        else arm(am, tickIntent(ctx), maxOf(wake, nowMs + 1_000))

        // Gentle hourly nudge while anything is waiting for a time (not pushed back by every edit).
        if (store.inbox().isNotEmpty()) {
            var at = p.getLong("inboxAt", 0L)
            if (at == 0L) at = nowMs + HOUR_MS
            if (at < nowMs) at = nowMs + 5_000
            p.edit().putLong("inboxAt", at).apply()
            arm(am, inboxIntent(ctx), at)
        } else {
            am.cancel(inboxIntent(ctx))
            p.edit().remove("inboxAt").apply()
        }
    }

    fun inboxAlerted(ctx: Context) {
        prefs(ctx).edit().putLong("inboxAt", System.currentTimeMillis() + HOUR_MS).apply()
    }

    private fun tickIntent(ctx: Context): PendingIntent = PendingIntent.getBroadcast(
        ctx, 1, Intent(ctx, ReminderReceiver::class.java).setAction(ACTION_TICK),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    private fun inboxIntent(ctx: Context): PendingIntent = PendingIntent.getBroadcast(
        ctx, 2, Intent(ctx, ReminderReceiver::class.java).setAction(ACTION_INBOX),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    private fun arm(am: AlarmManager, pending: PendingIntent, atMs: Long) {
        val exactOk = android.os.Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()
        try {
            if (exactOk) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, pending)
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, pending)   // inexact fallback
        } catch (e: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, pending)
        }
    }
}
