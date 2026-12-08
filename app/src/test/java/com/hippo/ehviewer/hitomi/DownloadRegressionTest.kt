package com.hippo.ehviewer.hitomi

import android.app.Application
import android.content.Context
import com.hippo.beerbelly.SimpleDiskCache
import com.hippo.ehviewer.EhApplication
import com.hippo.ehviewer.R
import com.hippo.ehviewer.Settings
import com.hippo.ehviewer.client.EhClient
import com.hippo.ehviewer.client.EhEngine
import com.hippo.ehviewer.client.data.GalleryDetail
import com.hippo.ehviewer.client.data.GalleryInfo
import com.hippo.ehviewer.client.parser.GalleryPageParser
import com.hippo.ehviewer.spider.SpiderDen
import com.hippo.ehviewer.spider.SpiderQueen
import com.hippo.unifile.UniFile
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class,
    shadows = [DownloadRegressionTest.ApplicationShadow::class, DownloadRegressionTest.EngineShadow::class])
class DownloadRegressionTest {
    companion object {
        var requests = 0
        var resolutions = 0
        var failUntil = 0
        var metadataFailures = 0
        lateinit var client: OkHttpClient
        lateinit var cache: SimpleDiskCache
    }

    @Implements(EhApplication::class)
    class ApplicationShadow {
        companion object {
            @Implementation @JvmStatic fun getOkHttpClient(context: Context) = client
            @Implementation @JvmStatic fun getImageOkHttpClient(context: Context) = client
            @Implementation @JvmStatic fun getSpiderInfoCache(context: Context) = cache
        }
    }

    @Implements(EhEngine::class)
    class EngineShadow {
        companion object {
            @Implementation @JvmStatic
            fun getGalleryPage(task: EhClient.Task?, http: OkHttpClient, url: String, gid: Long, token: String): GalleryPageParser.Result {
                resolutions++
                if (resolutions <= metadataFailures) throw IllegalStateException("temporary metadata failure")
                return GalleryPageParser.Result().apply { imageUrl = "https://test.invalid/image.png" }
            }
        }
    }

    @Before fun setup() {
        val context = RuntimeEnvironment.getApplication()
        Settings.initialize(context)
        requests = 0
        resolutions = 0
        failUntil = 0
        metadataFailures = 0
        cache = SimpleDiskCache(File(context.cacheDir, "regression-spider"), 1024 * 1024)
        client = OkHttpClient.Builder().addInterceptor { chain ->
            requests++
            val code = if (requests <= failUntil) 503 else 200
            val network = Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(code).message("synthetic image").build()
            network.newBuilder().networkResponse(network)
                .body(byteArrayOf(137.toByte(), 80, 78, 71).toResponseBody("image/png".toMediaType())).build()
        }.build()
    }

    private fun runDownload(interrupted: Boolean = false): Pair<Int, File> {
        val ctor = SpiderQueen::class.java.getDeclaredConstructor(EhApplication::class.java, GalleryInfo::class.java)
        ctor.isAccessible = true
        val queen = ctor.newInstance(EhApplication(), GalleryInfo().apply { gid = 42; token = HitomiBridge.TOKEN })
        fun field(name: String) = SpiderQueen::class.java.getDeclaredField(name).apply { isAccessible = true }
        field("mPageStateArray").set(queen, intArrayOf(SpiderQueen.STATE_DOWNLOADING))
        field("mDownloadDelay").setInt(queen, 0)
        val den = field("mSpiderDen").get(queen) as SpiderDen
        val destination = File(RuntimeEnvironment.getApplication().cacheDir, "page-${System.nanoTime()}").apply { mkdirs() }
        SpiderDen::class.java.getDeclaredField("mDownloadDir").apply { isAccessible = true }.set(den, UniFile.fromFile(destination))
        den.setMode(SpiderQueen.MODE_DOWNLOAD)
        val workerClass = Class.forName("com.hippo.ehviewer.spider.SpiderQueen" + '$' + "SpiderWorker")
        val worker = workerClass.getDeclaredConstructor(SpiderQueen::class.java).apply { isAccessible = true }.newInstance(queen)
        val method = workerClass.getDeclaredMethod("downloadImage", Long::class.javaPrimitiveType, Int::class.javaPrimitiveType,
            String::class.java, String::class.java, Boolean::class.javaPrimitiveType).apply { isAccessible = true }
        val executor = Executors.newSingleThreadExecutor()
        try {
            val result = executor.submit<Boolean> {
                if (interrupted) Thread.currentThread().interrupt()
                method.invoke(worker, 42L, 0, HitomiBridge.TOKEN, null, false) as Boolean
            }.get(20, TimeUnit.SECONDS)
            assertEquals(!interrupted, result)
            return (field("mPageStateArray").get(queen) as IntArray)[0] to destination
        } finally { executor.shutdownNow() }
    }

    @Test fun imageSucceedsAfterThreeHttpFailuresWithoutEhSkipKey() {
        failUntil = 3
        val (state, dir) = runDownload()
        assertEquals(4, requests)
        assertEquals(4, resolutions)
        assertEquals(SpiderQueen.STATE_FINISHED, state)
        assertEquals(4L, dir.listFiles()!!.single().length())
    }

    @Test fun fourFailuresLeaveOneFailedPageAndNoIncompleteImage() {
        failUntil = 99
        val (state, dir) = runDownload()
        assertEquals(4, requests)
        assertEquals(SpiderQueen.STATE_FAILED, state)
        assertTrue(dir.listFiles()!!.isEmpty())
    }

    @Test fun temporaryImageUrlFailuresAreRetried() {
        metadataFailures = 2
        val (state, _) = runDownload()
        assertEquals(3, resolutions)
        assertEquals(1, requests)
        assertEquals(SpiderQueen.STATE_FINISHED, state)
    }

    @Test fun interruptedDownloadDoesNotStartOrRetryRequests() {
        runDownload(interrupted = true)
        assertEquals(0, resolutions)
        assertEquals(0, requests)
    }

    @Test fun downloadLayoutContainsNoRatingWidget() {
        val xml = RuntimeEnvironment.getApplication().resources.getLayout(R.layout.item_download)
        xml.use {
            while (xml.next() != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
                if (xml.eventType == org.xmlpull.v1.XmlPullParser.START_TAG) {
                    assertFalse(xml.name.contains("Rating"))
                }
            }
        }
    }

    @Test fun detailedDataExcludesEhPlaceholders() {
        val gd = GalleryDetail().apply {
            gid = 42; title = "Title"; titleJpn = "Title"; uploader = "Artist"
            pages = 9; language = "japanese"; token = "fake-token"; rating = 5f; favoriteCount = 123
        }
        val method = com.hippo.ehviewer.ui.scene.GalleryInfoScene::class.java.getDeclaredMethod("galleryRows", GalleryDetail::class.java).apply { isAccessible = true }
        val rows = method.invoke(null, gd) as Map<*, *>
        assertEquals("Artist", rows[R.string.hitomi_info_artist])
        assertEquals("日语", rows[R.string.key_language])
        assertEquals("https://hitomi.la/galleries/42.html", rows[R.string.key_url])
        for (key in listOf(R.string.key_token, R.string.key_rating, R.string.key_rating_count,
            R.string.key_torrents, R.string.key_torrent_url, R.string.key_visible, R.string.key_parent,
            R.string.key_favorite_count, R.string.favorite_name, R.string.key_title_jpn)) assertFalse(rows.containsKey(key))
    }
}
