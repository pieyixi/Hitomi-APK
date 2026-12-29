package app.hitomi.engine.bridge

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/** Keep result positions fixed while independently completed rows become usable. */
internal suspend fun <T : Any> loadOrderedPage(
    ids: IntArray,
    partial: ((List<T?>) -> Unit)?,
    load: suspend (Int) -> T,
): List<T> = coroutineScope {
    val slots = Semaphore(12)
    if (partial == null || ids.size < 2) {
        return@coroutineScope ids.map { id ->
            async(start = CoroutineStart.UNDISPATCHED) { slots.withPermit { load(id) } }
        }.awaitAll()
    }

    val completed = Channel<IndexedValue<Result<T>>>(ids.size)
    ids.forEachIndexed { index, id ->
        launch(start = CoroutineStart.UNDISPATCHED) {
            val row = runCatching { slots.withPermit { load(id) } }
            completed.trySend(IndexedValue(index, row))
        }
    }
    val rows = MutableList<T?>(ids.size) { null }
    var remaining = ids.size
    while (remaining > 0) {
        var next: IndexedValue<Result<T>>? = completed.receive()
        while (next != null) {
            rows[next.index] = next.value.getOrThrow()
            remaining--
            next = completed.tryReceive().getOrNull()
        }
        if (remaining > 0) partial(rows.toList())
    }
    rows.map { requireNotNull(it) }
}
