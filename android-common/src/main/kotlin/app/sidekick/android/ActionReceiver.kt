package app.sidekick.android

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Done / Snooze buttons on the notification. Syncs to the other devices, which then go quiet too. */
class ActionReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val id = intent.getStringExtra("id") ?: return
        ctx.getSystemService(NotificationManager::class.java).cancel(id.hashCode())
        when (intent.action) {
            DONE -> Repo.mutate(ctx) { s, now -> s.complete(id, now) }
            SNOOZE -> Repo.mutate(ctx) { s, now -> s.snooze(id, 10, now) }
        }
    }

    companion object {
        const val DONE = "app.sidekick.DONE"
        const val SNOOZE = "app.sidekick.SNOOZE"
    }
}
