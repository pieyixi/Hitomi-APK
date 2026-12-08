package com.hippo.ehviewer.hitomi

import android.app.Application
import android.content.Context
import android.os.Parcel
import com.hippo.ehviewer.client.data.ListUrlBuilder
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import xyz.quaver.pupil.bridge.PupilData
import xyz.quaver.pupil.searchState
import xyz.quaver.pupil.settings
import xyz.quaver.pupil.util.DefaultQuery
import xyz.quaver.pupil.util.preferences

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class BookmarkInteropTest {
    @Before fun initializeLocalState() {
        val context = RuntimeEnvironment.getApplication()
        com.hippo.ehviewer.Settings.initialize(context)
        preferences = context.getSharedPreferences("pupil_interop", Context.MODE_PRIVATE)
        settings.init(context)
        searchState.init(context)
        DefaultQuery.init()
    }
    private val nested = """{"type":"and","queries":[{"type":"or","queries":[{"type":"tag","namespace":"artist","tag":"alpha"},{"type":"tag","namespace":"group","tag":"beta"}]},{"type":"not","query":{"type":"tag","namespace":"language","tag":"english"}}]}"""

    @Test fun `EH bookmark round trip retains Pupil nested query page sorting and page size`() {
        PupilData.restoreSearchSettings("POPULAR_WEEK", 50, DefaultQuery.signature)
        val before = ListUrlBuilder().apply { setPupilQueryJson(nested); pageIndex = 37 }
        val saved = before.toQuickSearch()
        val after = ListUrlBuilder().apply { set(saved) }
        assertEquals(nested, after.pupilQueryJson)
        assertEquals(37, after.pageIndex)
        assertEquals(50, PupilData.perPage())
        assertEquals("POPULAR_WEEK", PupilData.sortName())
        assertEquals(before.build(), after.build())
        assertTrue(before.equalsQuickSearch(saved))
    }
    @Test fun `native parcel restore retains the full Pupil query and exact page`() {
        val before = ListUrlBuilder().apply { setPupilQueryJson(nested); pageIndex = 84 }
        val parcel = Parcel.obtain()
        try {
            before.writeToParcel(parcel, 0); parcel.setDataPosition(0)
            val after = ListUrlBuilder.CREATOR.createFromParcel(parcel)
            assertEquals(nested, after.pupilQueryJson)
            assertEquals(84, after.pageIndex)
            assertEquals(before.build(), after.build())
        } finally { parcel.recycle() }
    }
    @Test fun `selecting another native tag clears the previous structured query`() {
        val builder = ListUrlBuilder().apply { setPupilQueryJson(nested); set("artist:another author") }
        assertNull(builder.pupilQueryJson)
        assertTrue(builder.build().contains("another"))
    }
    @Test fun `Hitomi preview navigation passes the original strict EH parser without shifting page numbers`() {
        for (index in listOf(0, 39, 40, 149)) {
            val parsed = com.hippo.ehviewer.client.parser.GalleryPageUrlParser.parse(HitomiBridge.previewPageUrl(1234567, index))
            assertNotNull(parsed)
            assertEquals(1234567L, parsed!!.gid)
            assertEquals(index, parsed.page)
        }
    }
}
