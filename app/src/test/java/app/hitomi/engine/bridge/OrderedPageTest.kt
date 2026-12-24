package app.hitomi.engine.bridge

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class OrderedPageTest {
    @Test
    fun aReadyCardDoesNotWaitForTheFirstCardOrAFixedBatch() = runBlocking {
        val otherRows = CompletableDeferred<Unit>()
        val first = CompletableDeferred<List<Int?>>()
        val page = async {
            loadOrderedPage(intArrayOf(8, 5, 1, 3, 9, 7), { first.complete(it) }) { id ->
                if (id != 5) otherRows.await()
                id
            }
        }
        assertEquals(listOf(null, 5, null, null, null, null), withTimeout(2_000) { first.await() })
        assertFalse(page.isCompleted)
        otherRows.complete(Unit)
        assertEquals(listOf(8, 5, 1, 3, 9, 7), page.await())
    }

    @Test
    fun alreadyReadyPagesOnlyEmitTheFinalResult() = runBlocking {
        var emitted = false
        val result = loadOrderedPage(intArrayOf(2, 1), { emitted = true }) { it }
        assertFalse(emitted)
        assertEquals(listOf(2, 1), result)
    }
}
