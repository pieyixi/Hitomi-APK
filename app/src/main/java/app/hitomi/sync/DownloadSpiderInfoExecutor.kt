package app.hitomi.sync

import android.os.Handler
import android.os.Looper
import android.util.Log
import app.hitomi.callBack.SpiderInfoReadCallBack
import app.hitomi.client.data.GalleryInfo
import app.hitomi.dao.DownloadInfo
import app.hitomi.core.util.IoThreadPoolExecutor
import app.hitomi.spider.SpiderDen
import app.hitomi.spider.SpiderInfo
import app.hitomi.spider.SpiderQueen

class DownloadSpiderInfoExecutor(
    private val mList: MutableList<DownloadInfo>,
    private val callBack: SpiderInfoReadCallBack?
) {
    var handler: Handler = Handler(Looper.getMainLooper())

    val resultMap: MutableMap<Long?, SpiderInfo?> = HashMap<Long?, SpiderInfo?>()


    fun execute() {
        val snapshot = ArrayList(mList)
        IoThreadPoolExecutor.instance.execute(Runnable {
            for (i in snapshot.indices) {
                val info = snapshot[i]
                try {
                    resultMap.put(info.gid, getSpiderInfo(info))
                } catch (e: OutOfMemoryError) {
                    Log.e(TAG, "OOM reading spider info header for gid=" + info.gid, e)
                    resultMap.put(info.gid, null)
                } catch (e: Exception) {
                    Log.e(TAG, "Failed reading spider info header for gid=" + info.gid, e)
                    resultMap.put(info.gid, null)
                }
            }
            handler.post(Runnable {
                if (callBack == null) {
                    return@Runnable
                }
                callBack.resultCallBack(resultMap)
            })
        })
    }

    private fun getSpiderInfo(info: GalleryInfo): SpiderInfo? {
        val spiderInfo: SpiderInfo?
        val mDownloadDir = SpiderDen.getGalleryDownloadDir(info)
        if (mDownloadDir != null && mDownloadDir.isDirectory()) {
            val file = mDownloadDir.findFile(SpiderQueen.SPIDER_INFO_FILENAME)
            spiderInfo = SpiderInfo.readHeader(file)
            if (spiderInfo != null && spiderInfo.gid == info.gid &&
                spiderInfo.token == info.token
            ) {
                return spiderInfo
            }
        }
        return null
    }

    companion object {
        private const val TAG = "DownloadSpiderInfoExec"
    }
}
