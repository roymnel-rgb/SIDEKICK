package app.sidekick.phone

import android.app.Application
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.os.Environment
import app.sidekick.android.AlarmScheduler
import app.sidekick.android.Repo
import app.sidekick.core.FolderSync
import java.nio.file.Path

/**
 * Keeps the phone in step with your Linux laptop through a Syncthing folder (no server).
 * Point Syncthing on both devices at  <internal storage>/Sync/sidekick  and grant "All files access".
 */
object FolderBridge {
    fun dir(): Path = Environment.getExternalStorageDirectory().toPath().resolve("Sync/sidekick")

    fun canUse(): Boolean = android.os.Build.VERSION.SDK_INT < 30 || Environment.isExternalStorageManager()

    /** Pull the laptop's changes, write ours. Safe to call often; does nothing until permission is granted. */
    fun sync(ctx: Context) {
        if (!canUse()) return
        runCatching {
            val store = Repo.get(ctx)
            if (FolderSync.sync(dir(), store.deviceId(), store) > 0) {
                Repo.save(ctx)
                AlarmScheduler.rescheduleAll(ctx)
                app.sidekick.android.SyncBridge.push(ctx)       // pass laptop changes on to the watch
            }
        }
    }
}

class SidekickApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Repo.extraSync = { FolderBridge.sync(it) }
        // Every 15 minutes (Android's minimum), pull changes made on the laptop.
        val js = getSystemService(JobScheduler::class.java)
        js.schedule(JobInfo.Builder(1, ComponentName(this, FolderSyncJob::class.java))
            .setPeriodic(15 * 60 * 1000L).setPersisted(true).build())
        AlarmScheduler.rescheduleAll(this)
    }
}

class FolderSyncJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        Thread {
            FolderBridge.sync(this)
            // Safety net: every 15 minutes, re-arm the alarm and alert for anything that slipped past
            // (for example if the phone's battery manager killed the app).
            app.sidekick.android.ReminderReceiver.handleTick(this)
            jobFinished(params, false)
        }.start()
        return true
    }
    override fun onStopJob(params: JobParameters) = false
}
