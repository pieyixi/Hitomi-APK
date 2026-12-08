package com.hippo.ehviewer.hitomi

import android.app.Application
import android.content.Context
import android.view.ContextThemeWrapper
import com.hippo.ehviewer.R
import com.hippo.ehviewer.client.data.GalleryInfo
import com.hippo.ehviewer.client.parser.GalleryListParser
import com.hippo.widget.ContentLayout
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

        override fun getPageData(taskId: Int, type: Int, page: Int) { requestedTask = taskId }
        override fun getPageData(taskId: Int, type: Int, page: Int, append: String?) = Unit
        override fun getExPageData(pageAction: Int, taskId: Int, page: Int) = Unit
        override fun getContext() = context
        override fun notifyDataSetChanged() = Unit
        override fun notifyItemRangeRemoved(positionStart: Int, itemCount: Int) = Unit
        override fun notifyItemRangeInserted(positionStart: Int, itemCount: Int) {
            appended += positionStart to itemCount
        }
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
        helper.showFirstRows(task, result(), listOf(initial))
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

    @Test fun `a superseded request cannot append to a replacement page`() {
        val helper = helper()
        helper.firstRefresh()
        val oldTask = helper.requestedTask
        helper.showFirstRows(oldTask, result(), listOf(row(1)))
        helper.firstRefresh()
        val newTask = helper.requestedTask
        helper.onGetPageData(newTask, result(), listOf(row(3)))
        helper.onGetPageData(oldTask, result(), listOf(row(1), row(2)))
        assertEquals(listOf(3L), helper.data.map { it.gid })
        assertFalse(helper.hasPartialFirstPage())
    }
}
