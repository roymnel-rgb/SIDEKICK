package app.sidekick.android

import android.content.Context
import com.google.android.gms.tasks.Tasks
import com.google.android.gms.wearable.Asset
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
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
        // A plain string is capped near 100 KB (a few hundred reminders). An Asset has no such limit; gzip keeps it tiny.
        req.dataMap.putAsset("gz", Asset.createFromBytes(gzip(Repo.get(ctx).toJson().toByteArray(Charsets.UTF_8))))
        req.dataMap.putLong("t", System.currentTimeMillis())   // forces a change event every time
        Wearable.getDataClient(ctx).putDataItem(req.asPutDataRequest().setUrgent())
    }

    fun gzip(b: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { it.write(b) }
        return out.toByteArray()
    }
}

class SyncListenerService : WearableListenerService() {
    override fun onDataChanged(events: DataEventBuffer) {
        val me = Repo.get(this).deviceId()
        for (e in events) {
            if (e.type != DataEvent.TYPE_CHANGED) continue
            val path = e.dataItem.uri.path ?: continue
            if (path == "/sidekick/reminders/$me") continue          // my own publication
            val map = DataMapItem.fromDataItem(e.dataItem).dataMap
            val json = map.getAsset("gz")?.let { asset ->
                runCatching {
                    val fd = Tasks.await(Wearable.getDataClient(this).getFdForAsset(asset))
                    try { GZIPInputStream(fd.inputStream).use { String(it.readBytes(), Charsets.UTF_8) } } finally { fd.release() }
                }.getOrNull()
            } ?: map.getString("json") ?: continue
            Repo.mergeRemote(this, json)
        }
    }
}
