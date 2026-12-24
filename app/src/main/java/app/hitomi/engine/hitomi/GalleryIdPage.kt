package app.hitomi.engine.hitomi

data class GalleryIdPage(val index: Int, val pageCount: Int, val totalItems: Int, val ids: IntArray)

/** Selects one page in display order without copying or reordering the full index. */
fun IntArray.galleryPage(requestedPage: Int, pageSize: Int, reverse: Boolean = false): GalleryIdPage {
    require(pageSize > 0)
    if (isEmpty()) return GalleryIdPage(0, 0, 0, IntArray(0))

    val lastPage = lastIndex / pageSize
    val page = requestedPage.coerceIn(0, lastPage)
    val start = page * pageSize
    val count = minOf(pageSize, size - start)
    val pageIds = if (reverse) IntArray(count) { this[lastIndex - start - it] }
    else copyOfRange(start, start + count)
    return GalleryIdPage(page, lastPage + 1, size, pageIds)
}
