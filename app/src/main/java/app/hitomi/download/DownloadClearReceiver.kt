package app.hitomi.download

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class DownloadClearReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (DownloadService.ACTION_CLEAR == intent?.action) {
            DownloadService.clear()
        }
    }
}
