package app.sidekick.android

import android.content.Context
import app.sidekick.core.Reminder
import app.sidekick.core.ReminderStore
import java.io.File
import java.time.ZonedDateTime
import java.util.UUID

/**
 * The device's copy of all reminders, saved in app storage (survives reboots).
 * Every change goes through [mutate]: apply, save, re-arm alarms, push to the paired device.
 */
object Repo {
    private var store: ReminderStore? = null

    /** Phone sets this to also write the Syncthing folder (see FolderBridge). */
    @Volatile var extraSync: ((Context) -> Unit)? = null

    @Synchronized
    fun get(ctx: Context): ReminderStore {
        store?.let { return it }
        val s = ReminderStore(deviceId(ctx))
        val f = file(ctx)
        if (f.exists()) runCatching { s.merge(ReminderStore.decode(f.readText())) }
        store = s
        return s
    }

    @Synchronized
    fun mutate(ctx: Context, push: Boolean = true, block: (ReminderStore, ZonedDateTime) -> Unit) {
        val s = get(ctx)
        block(s, ZonedDateTime.now())
        s.prune(ZonedDateTime.now())
        save(ctx)
        AlarmScheduler.rescheduleAll(ctx)
        if (push) {
            SyncBridge.push(ctx)
            extraSync?.invoke(ctx)
        }
    }

    /** Merge reminders received from another device. Does not push back (avoids ping-pong). */
    @Synchronized
    fun mergeRemote(ctx: Context, json: String) {
        val remote = runCatching { ReminderStore.decode(json) }.getOrNull() ?: return
        val s = get(ctx)
        if (s.merge(remote) > 0) {
            save(ctx)
            AlarmScheduler.rescheduleAll(ctx)
        }
    }

    @Synchronized
    fun save(ctx: Context) {
        val s = get(ctx)
        val f = file(ctx)
        val tmp = File(f.path + ".tmp")
        tmp.writeText(s.toJson())
        tmp.renameTo(f)
    }

    fun active(ctx: Context): List<Reminder> = get(ctx).active()

    private fun file(ctx: Context) = File(ctx.filesDir, "reminders.json")

    private fun deviceId(ctx: Context): String {
        val p = ctx.getSharedPreferences("sidekick", Context.MODE_PRIVATE)
        return p.getString("device_id", null) ?: ("android-" + UUID.randomUUID().toString().take(8))
            .also { p.edit().putString("device_id", it).apply() }
    }
}
