package xyz.quaver.pupil.bridge

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/** Return the first screen's ordered rows while the rest of the page is loading. */
internal suspend fun <T> loadOrderedPage(
    ids: IntArray,
    firstRows: ((List<T>) -> Unit)?,
    load: suspend (Int) -> T,
): List<T> = coroutineScope {
    val slots = Semaphore(6)
    val rows = ids.map { id ->
        async(start = CoroutineStart.UNDISPATCHED) { slots.withPermit { load(id) } }
    }
    if (firstRows != null && rows.size > 4) {
        val first = rows.take(4).awaitAll()
        if (rows.subList(4, rows.size).any { !it.isCompleted }) firstRows(first)
    }
    rows.awaitAll()
}
