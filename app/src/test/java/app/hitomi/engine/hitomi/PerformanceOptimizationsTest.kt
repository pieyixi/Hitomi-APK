package app.hitomi.engine.hitomi

import app.hitomi.engine.bridge.HitomiData
import app.hitomi.engine.util.tagsMatchingTranslation
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicInteger

class PerformanceOptimizationsTest {

    @Test
    fun `thumbnailUrlWithSnapshot routes subdomains identically`() {
        val hash = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abc12a"
        val file = GalleryFiles(
            width = 1200,
            hash = hash,
            haswebp = 1,
            name = "001.jpg",
            height = 1600,
        )
        // Last 3 hex chars are "12a" -> g = 0xa12 = 2578
        val snap = Gg.Snapshot(defaultRoute = 0, map = mapOf(0xa12 to 1), b = "123/", retrievedAt = 1L)
        val bigUrl = thumbnailUrlWithSnapshot(snap, file, small = false)
        val smallUrl = thumbnailUrlWithSnapshot(snap, file, small = true)

        assertEquals(
            "https://btn.gold-usergeneratedcontent.net/webpbigtn/a/12/$hash.webp",
            bigUrl,
        )
        assertEquals(
            "https://btn.gold-usergeneratedcontent.net/webpsmalltn/a/12/$hash.webp",
            smallUrl,
        )
    }

    @Test
    fun `nozomi cache decodes big-endian ints, reuses hits, clones for RANDOM, and honors Revalidate`() = runBlocking {
        val expected = intArrayOf(101, 202, 303, 404)
        val buf = ByteBuffer.allocate(expected.size * 4).order(ByteOrder.BIG_ENDIAN)
        expected.forEach(buf::putInt)
        val payload = buf.array()
        val calls = AtomicInteger(0)

        val http = HttpClient(OkHttp) {
            engine {
                addInterceptor { chain ->
                    calls.incrementAndGet()
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(payload.toResponseBody("application/octet-stream".toMediaType()))
                        .build()
                }
            }
        }
        try {
            val client = HitomiClient(http, http)
            val args = SearchArgs("all", "index", "all")

            val first = client.getGalleryIDsFromNozomi(args, SortMode.DATE_ADDED)
            assertArrayEquals(expected, first)
            assertEquals(1, calls.get())

            // Second read hits cache
            val second = client.getGalleryIDsFromNozomi(args, SortMode.DATE_ADDED)
            assertArrayEquals(expected, second)
            assertEquals(1, calls.get())

            // RANDOM clones so callers shuffling do not mutate cached array
            val randomCopy = client.getGalleryIDsFromNozomi(args, SortMode.RANDOM)
            assertArrayEquals(expected, randomCopy)
            assertNotSame(first, randomCopy)
            randomCopy[0] = -1
            assertArrayEquals(expected, client.getGalleryIDsFromNozomi(args, SortMode.DATE_ADDED))
            assertEquals(1, calls.get())

            // Revalidate bypasses cache
            val refreshed = withContext(Revalidate()) {
                client.getGalleryIDsFromNozomi(args, SortMode.DATE_ADDED)
            }
            assertArrayEquals(expected, refreshed)
            assertEquals(2, calls.get())
        } finally {
            http.close()
        }
    }

    @Test
    fun `tagsMatchingTranslation ranks prefix matches before substring matches`() {
        val map = mapOf(
            "big breasts" to "巨乳",
            "small breasts" to "贫乳",
            "huge breasts" to "超巨乳",
        )
        assertEquals(listOf("big breasts", "huge breasts"), map.tagsMatchingTranslation("巨乳"))
    }

    @Test
    fun `getGalleryInfo strips only leading assignment prefix`() = runBlocking {
        val body = """
            var galleryinfo = {"id":"42","title":"var galleryinfo = literal","type":"doujinshi","date":"2026-01-01","files":[]}
        """.trimIndent()
        val http = HttpClient(OkHttp) {
            engine {
                addInterceptor { chain ->
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(body.toResponseBody("application/javascript".toMediaType()))
                        .build()
                }
            }
        }
        try {
            val info = HitomiClient(http, http).getGalleryInfo(42)
            assertEquals("42", info.id)
            assertEquals("var galleryinfo = literal", info.title)
        } finally {
            http.close()
        }
    }

    @Test
    fun `capPopularIds limits popular feed to at most two pages and 50 items`() {
        val large = IntArray(1000) { it + 1 }
        val defaultPage = HitomiData.capPopularIds(large, 25).galleryPage(0, 25)
        assertEquals(50, defaultPage.totalItems)
        assertEquals(2, defaultPage.pageCount)
        assertEquals(25, defaultPage.ids.size)

        val smallPage = HitomiData.capPopularIds(large, 10).galleryPage(0, 10)
        assertEquals(20, smallPage.totalItems)
        assertEquals(2, smallPage.pageCount)

        val hugePage = HitomiData.capPopularIds(large, 60).galleryPage(0, 60)
        assertEquals(50, hugePage.totalItems)
        assertEquals(1, hugePage.pageCount)

        val tiny = intArrayOf(1, 2, 3)
        assertArrayEquals(tiny, HitomiData.capPopularIds(tiny, 25))
    }
}
