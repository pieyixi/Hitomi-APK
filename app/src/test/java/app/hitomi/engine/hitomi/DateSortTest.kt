package app.hitomi.engine.hitomi

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DateSortTest {
    @Test
    fun reverseModeUsesTheSameDateIndex() {
        val args = SearchArgs("artist", "example", "japanese")
        val all = SearchArgs("all", "index", "all")
        for (mode in listOf(SortMode.DATE_ADDED, SortMode.DATE_PUBLISHED)) {
            val reversed = mode.toggleDateDirection()
            assertTrue(reversed.isAscending)
            assertEquals(mode, reversed.indexMode)
            assertEquals(mode, reversed.toggleDateDirection())
            assertEquals(nozomiAddressFromArgs(args, mode), nozomiAddressFromArgs(args, reversed))
            assertEquals(nozomiAddressFromArgs(all, mode), nozomiAddressFromArgs(all, reversed))
        }
    }

    @Test
    fun reversePagesKeepOrderAcrossPageBoundaries() {
        val ids = intArrayOf(50, 20, 40, 30, 10)

        assertArrayEquals(intArrayOf(50, 20), ids.galleryPage(0, 2).ids)
        assertArrayEquals(intArrayOf(10, 30), ids.galleryPage(0, 2, reverse = true).ids)
        assertArrayEquals(intArrayOf(40, 20), ids.galleryPage(1, 2, reverse = true).ids)
        val end = ids.galleryPage(Int.MAX_VALUE, 2, reverse = true)
        assertEquals(2, end.index)
        assertEquals(3, end.pageCount)
        assertEquals(5, end.totalItems)
        assertArrayEquals(intArrayOf(50), end.ids)
        assertArrayEquals(intArrayOf(50, 20, 40, 30, 10), ids)
    }

    @Test
    fun emptyResultsHaveNoPagesInEitherDirection() {
        val page = IntArray(0).galleryPage(100, 25, reverse = true)
        assertEquals(0, page.index)
        assertEquals(0, page.pageCount)
        assertEquals(0, page.totalItems)
        assertArrayEquals(IntArray(0), page.ids)
    }

    @Test
    fun dateSortingRanksTextHitsWhenTheyDetermineResultOrder() {
        val text = SearchQuery.Tag(tag = "example")
        val tag = SearchQuery.Tag("artist", "example")
        val mode = SortMode.DATE_PUBLISHED

        assertTrue(text.needsRanking(mode))
        assertTrue(SearchQuery.And(listOf(text, tag)).needsRanking(mode))
        assertFalse(SearchQuery.And(listOf(tag, text)).needsRanking(mode))
        assertFalse(text.needsRanking(SortMode.POPULAR_TODAY))
    }

    @Test
    fun searchArgsPreservesColonsInsideTagValue() {
        val parsed = SearchArgs.fromQuery("series:re:zero")
        assertEquals("series", parsed?.area)
        assertEquals("re:zero", parsed?.tag)
        assertEquals("all", parsed?.language)
    }
}
