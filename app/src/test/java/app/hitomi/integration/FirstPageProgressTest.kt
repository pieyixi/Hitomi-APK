package app.hitomi.integration

import android.app.Application
import android.content.Context
import android.view.ContextThemeWrapper
import app.hitomi.R
import app.hitomi.client.data.GalleryInfo
import app.hitomi.client.parser.GalleryListParser
import app.hitomi.core.widget.ContentLayout
import app.hitomi.core.widget.TrackLoadingBar
import android.view.View
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class FirstPageProgressTest {
    private class Helper(private val context: Context) : ContentLayout.ContentHelper<GalleryInfo>() {
        var requestedTask = -1
        val appended = mutableListOf<Pair<Int, Int>>()
        val replaced = mutableListOf<Int>()

        override fun getPageData(taskId: Int, type: Int, page: Int) { requestedTask = taskId }
        override fun getPageData(taskId: Int, type: Int, page: Int, append: String?) = Unit
        override fun getExPageData(pageAction: Int, taskId: Int, page: Int) = Unit
        override fun getContext() = context
        override fun notifyDataSetChanged() = Unit
        override fun notifyItemRangeRemoved(positionStart: Int, itemCount: Int) = Unit
        override fun notifyItemRangeInserted(positionStart: Int, itemCount: Int) {
            appended += positionStart to itemCount
        }
        override fun notifyItemReplaced(position: Int) { replaced += position }
        override fun isPendingRow(row: GalleryInfo) = row.pendingLoad
        override fun isDuplicate(d1: GalleryInfo, d2: GalleryInfo) = d1.gid == d2.gid
    }

    private fun helper(): Helper {
        val context = ContextThemeWrapper(RuntimeEnvironment.getApplication(), R.style.AppTheme_Dark)
        return Helper(context).also { ContentLayout(context).setHelper(it) }
    }

    private fun row(id: Long) = GalleryInfo().apply { gid = id }
    private fun result() = GalleryListParser.Result().apply {
        pages = 3
        nextPage = 1
        resultCount = "12"
    }

    @Test fun `first page is visible early and grows without replacing the visible rows`() {
        val helper = helper()
        helper.firstRefresh()
        val task = helper.requestedTask
        val initial = row(2)
        helper.showPartialPage(task, result(), listOf(initial))
        assertTrue(helper.hasPartialFirstPage())
        assertFalse(helper.canGoTo())
        assertSame(initial, helper.getDataAt(0))

        helper.onGetPageData(task, result(), listOf(row(2), row(5), row(7)))
        assertFalse(helper.hasPartialFirstPage())
        assertEquals(3, helper.pages)
        assertEquals(listOf(2L, 5L, 7L), helper.data.map { it.gid })
        assertSame(initial, helper.getDataAt(0))
        assertEquals(listOf(1 to 2), helper.appended)
    }

    @Test fun `a slow leading card fills its own slot and keeps ready cards bound`() {
        val helper = helper()
        helper.firstRefresh()
        val task = helper.requestedTask
        val first = row(2).apply { pendingLoad = true }
        val second = row(5)
        val third = row(7).apply { pendingLoad = true }
        helper.showPartialPage(task, result(), listOf(first, second, third))
        val readyFirst = row(2)
        helper.showPartialPage(task, result(), listOf(readyFirst, second, third))
        helper.onGetPageData(task, result(), listOf(readyFirst, second, row(7)))

        assertEquals(listOf(0, 2), helper.replaced)
        assertEquals(emptyList<Pair<Int, Int>>(), helper.appended)
        assertSame(second, helper.getDataAt(1))
        assertTrue(helper.data.none { it.pendingLoad })
        assertFalse(helper.hasPartialFirstPage())
    }

    @Test fun `a superseded request cannot append to a replacement page`() {
        val helper = helper()
        helper.firstRefresh()
        val oldTask = helper.requestedTask
        helper.showPartialPage(oldTask, result(), listOf(row(1)))
        helper.firstRefresh()
        val newTask = helper.requestedTask
        helper.onGetPageData(newTask, result(), listOf(row(3)))
        helper.onGetPageData(oldTask, result(), listOf(row(1), row(2)))
        assertEquals(listOf(3L), helper.data.map { it.gid })
        assertFalse(helper.hasPartialFirstPage())
    }

    @Test fun `footer pagination drives TrackLoadingBar visibility without text`() {
        val context = ContextThemeWrapper(RuntimeEnvironment.getApplication(), R.style.AppTheme_Dark)
        val layout = ContentLayout(context)
        val helper = Helper(context).also { layout.setHelper(it) }
        val bar = layout.findViewById<View>(R.id.partial_page_progress)
        assertTrue(bar is TrackLoadingBar)

        helper.doGetData(ContentLayout.ContentHelper.TYPE_NEXT_PAGE_KEEP_POS, 1, ContentLayout.ContentHelper.REFRESH_TYPE_FOOTER)
        assertEquals(View.VISIBLE, bar.visibility)

        val task = helper.requestedTask
        helper.onGetPageData(task, result(), listOf(row(10)))
        org.robolectric.shadows.ShadowLooper.idleMainLooper(200, java.util.concurrent.TimeUnit.MILLISECONDS)
        assertEquals(View.GONE, bar.visibility)
    }

    @Test fun `pull-up at the last page stops without re-fetching or showing TrackLoadingBar`() {
        val context = ContextThemeWrapper(RuntimeEnvironment.getApplication(), R.style.AppTheme_Dark)
        val layout = ContentLayout(context)
        val helper = Helper(context).also { layout.setHelper(it) }
        val bar = layout.findViewById<View>(R.id.partial_page_progress)

        helper.firstRefresh()
        val p0 = helper.requestedTask
        val twoPages = GalleryListParser.Result().apply { pages = 2; nextPage = 1; resultCount = "50" }
        helper.onGetPageData(p0, twoPages, listOf(row(1)))

        helper.doGetData(ContentLayout.ContentHelper.TYPE_NEXT_PAGE_KEEP_POS, 1, ContentLayout.ContentHelper.REFRESH_TYPE_FOOTER)
        val p1 = helper.requestedTask
        val lastPage = GalleryListParser.Result().apply { pages = 2; nextPage = 2; resultCount = "50" }
        helper.onGetPageData(p1, lastPage, listOf(row(2)))
        org.robolectric.shadows.ShadowLooper.idleMainLooper(200, java.util.concurrent.TimeUnit.MILLISECONDS)
        assertEquals(View.GONE, bar.visibility)

        // Simulate RefreshLayout pull-up callback at the end (mEndPage == mPages == 2)
        helper.requestedTask = -1
        val field = ContentLayout.ContentHelper::class.java.getDeclaredField("mOnRefreshListener").apply { isAccessible = true }
        val listener = field.get(helper) as com.hippo.refreshlayout.RefreshLayout.OnRefreshListener
        listener.onFooterRefresh()
        assertEquals(-1, helper.requestedTask)
        assertEquals(View.GONE, bar.visibility)
    }
}
