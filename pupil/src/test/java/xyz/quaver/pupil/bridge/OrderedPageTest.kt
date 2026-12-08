package xyz.quaver.pupil.bridge

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class OrderedPageTest {
    @Test
    fun firstRowsRenderWhileLaterItemsAreStillWaiting() = runBlocking {
        val laterRows = CompletableDeferred<Unit>()
        val first = CompletableDeferred<List<Int>>()
        val page = async {
            loadOrderedPage(intArrayOf(8, 5, 1, 3, 9, 7), { first.complete(it) }) { id ->
                if (id == 9 || id == 7) laterRows.await()
                id
            }
        }
        assertEquals(listOf(8, 5, 1, 3), withTimeout(2_000) { first.await() })
        assertFalse(page.isCompleted)
        laterRows.complete(Unit)
        assertEquals(listOf(8, 5, 1, 3, 9, 7), page.await())
    }

    @Test
    fun shortPagesOnlyEmitTheFinalResult() = runBlocking {
        var emitted = false
        val result = loadOrderedPage(intArrayOf(2, 1), { emitted = true }) { it }
        assertFalse(emitted)
        assertEquals(listOf(2, 1), result)
    }
}
