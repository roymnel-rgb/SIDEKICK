package app.sidekick.android

import android.content.Context
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import com.google.android.gms.wearable.WearableListenerService

/**
 * Phone <-> watch sync over the Wearable Data Layer (Bluetooth, free, works anywhere the two are together).
 * Each side publishes its full reminder list under its own path; the other side merges it
 * (newest version of each reminder wins). If they're apart, each keeps working alone and catches up later.
 */
object SyncBridge {
    private const val PREFIX = "/sidekick/reminders/"

    fun push(ctx: Context) {
        val me = Repo.get(ctx).deviceId()
        val req = PutDataMapRequest.create(PREFIX + me)
        req.dataMap.putString("json", Repo.get(ctx).toJson())
        req.dataMap.putLong("t", System.currentTimeMillis())   // forces a change event every time
        Wearable.getDataClient(ctx).putDataItem(req.asPutDataRequest().setUrgent())
    }
}

class SyncListenerService : WearableListenerService() {
    override fun onDataChanged(events: DataEventBuffer) {
        val me = Repo.get(this).deviceId()
        for (e in events) {
            if (e.type != DataEvent.TYPE_CHANGED) continue
            val path = e.dataItem.uri.path ?: continue
            if (path == "/sidekick/reminders/$me") continue          // my own publication
            val json = DataMapItem.fromDataItem(e.dataItem).dataMap.getString("json") ?: continue
            Repo.mergeRemote(this, json)
        }
    }
}
