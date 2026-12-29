package app.hitomi.integration

import android.app.Application
import android.net.Uri
import app.hitomi.client.data.GalleryInfo
import app.hitomi.client.data.ListUrlBuilder
import app.hitomi.dao.DownloadInfo
import app.hitomi.engine.hitomi.decodeNode
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.nio.ByteBuffer
import java.nio.ByteOrder

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ReviewFixesRegressionTest {

    @Test
    fun `UserBackup accepts integer and legacy string start_transfer_time`() {
        UserBackup.validatePreferences(JSONObject().put("start_transfer_time", 15))
        UserBackup.validatePreferences(JSONObject().put("start_transfer_time", "15"))
        assertThrows(IllegalArgumentException::class.java) {
            UserBackup.validatePreferences(JSONObject().put("start_transfer_time", 999))
        }
        assertThrows(IllegalArgumentException::class.java) {
            UserBackup.validatePreferences(JSONObject().put("start_transfer_time", "invalid"))
        }
    }

    @Test
    fun `MODE_WHATS_HOT includes page query parameter when pageIndex greater than zero`() {
        val lub = ListUrlBuilder()
        lub.setMode(ListUrlBuilder.MODE_WHATS_HOT)
        lub.setPageIndex(0)
        assertTrue(!lub.build().contains("page="))

        lub.setPageIndex(2)
        assertTrue(lub.build().endsWith("?page=2"))
    }

    @Test
    fun `HitomiBridge parses multi-word tag routes and page numbers`() {
        val (tagQuery, tagPage) = HitomiBridge.parsePathRoute(
            Uri.parse("https://e-hentai.org/tag/female%3Abig+breasts/2")
        )
        assertNotNull(tagQuery)
        assertTrue(tagQuery!!.contains("female"))
        assertTrue(tagQuery.contains("big breasts"))
        assertEquals(2, tagPage)

        val (uploaderQuery, uploaderPage) = HitomiBridge.parsePathRoute(
            Uri.parse("https://e-hentai.org/uploader/mizuryu+kei/1")
        )
        assertNotNull(uploaderQuery)
        assertTrue(uploaderQuery!!.contains("artist"))
        assertTrue(uploaderQuery.contains("mizuryu kei"))
        assertEquals(1, uploaderPage)
    }

    @Test
    fun `DownloadInfo JSON round-trip preserves fields without ClassCastException`() {
        val json = com.alibaba.fastjson.JSONObject().apply {
            put("gid", 123456L)
            put("token", "0000000000")
            put("title", "Test Gallery")
            put("simpleLanguage", "japanese")
            put("rated", false)
            put("rating", -1.0f)
            put("state", DownloadInfo.STATE_FINISH)
            put("total", 20)
            put("finished", 20)
            put("archiveUri", "content://example/test.zip")
        }
        val info = DownloadInfo.downloadInfoFromJson(json)
        assertEquals(123456L, info.gid)
        assertEquals("japanese", info.simpleLanguage)
        assertEquals(DownloadInfo.STATE_FINISH, info.state)
        assertEquals("content://example/test.zip", info.archiveUri)

        val base = GalleryInfo.galleryInfoFromJson(json)
        assertEquals("japanese", base.simpleLanguage)
    }

    @Test
    fun `decodeNode rejects truncated and corrupt b-tree buffers`() {
        assertThrows(Exception::class.java) { decodeNode(ByteArray(0)) }
        val negativeKeys = ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN).putInt(-1).array()
        assertThrows(Exception::class.java) { decodeNode(negativeKeys) }
        val hugeKeys = ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN).putInt(999).array()
        assertThrows(Exception::class.java) { decodeNode(hugeKeys) }
    }
}
