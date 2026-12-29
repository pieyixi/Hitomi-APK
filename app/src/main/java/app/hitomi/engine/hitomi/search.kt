/*
 *    Copyright 2019 tom5079
 *
 *    Licensed under the Apache License, Version 2.0 (the "License");
 *    you may not use this file except in compliance with the License.
 *    You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 *    Unless required by applicable law or agreed to in writing, software
 *    distributed under the License is distributed on an "AS IS" BASIS,
 *    WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 *    See the License for the specific language governing permissions and
 *    limitations under the License.
 */

package app.hitomi.engine.hitomi

import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.jsonArray
import app.hitomi.engine.util.Crashlytics
import app.hitomi.engine.util.content
import app.hitomi.engine.util.heapUsage
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext
import kotlin.math.min

data class SearchArgs(
    val area: String?,
    val tag: String,
    val language: String,
) {
    companion object {
        fun fromQuery(query: String): SearchArgs? {
            if (!query.contains(':')) {
                return null
            }

            val (left, right) = query.split(':', limit = 2)

            return when (left) {
                "male", "female" -> SearchArgs("tag", query, "all")
                "language" -> SearchArgs("all", "index", right)
                else -> SearchArgs(left, right, "all")
            }
        }
    }
}

enum class SortMode {
    DATE_ADDED,
    DATE_PUBLISHED,
    POPULAR_TODAY,
    POPULAR_WEEK,
    POPULAR_MONTH,
    POPULAR_YEAR,
    RANDOM,
    DATE_ADDED_ASCENDING,
    DATE_PUBLISHED_ASCENDING;

    // Both directions use the same index, which is served newest first.
    val indexMode: SortMode
        get() = when (this) {
            DATE_ADDED_ASCENDING -> DATE_ADDED
            DATE_PUBLISHED_ASCENDING -> DATE_PUBLISHED
            else -> this
        }

    val isDate: Boolean
        get() = indexMode == DATE_ADDED || indexMode == DATE_PUBLISHED

    val isAscending: Boolean
        get() = this != indexMode

    internal fun toggleDateDirection(): SortMode = when (this) {
        DATE_ADDED -> DATE_ADDED_ASCENDING
        DATE_PUBLISHED -> DATE_PUBLISHED_ASCENDING
        else -> indexMode
    }


    val orderBy: String
        get() = when (this) {
            DATE_ADDED, DATE_ADDED_ASCENDING, DATE_PUBLISHED, DATE_PUBLISHED_ASCENDING, RANDOM -> "date"
            POPULAR_TODAY, POPULAR_WEEK, POPULAR_MONTH, POPULAR_YEAR -> "popular"
        }

    val orderByKey: String
        get() = when (this) {
            DATE_ADDED, DATE_ADDED_ASCENDING, RANDOM -> "added"
            DATE_PUBLISHED, DATE_PUBLISHED_ASCENDING -> "published"
            POPULAR_TODAY -> "today"
            POPULAR_WEEK -> "week"
            POPULAR_MONTH -> "month"
            POPULAR_YEAR -> "year"
        }
}

//searchlib.js
const val separator = "-"
const val extension = ".html"
const val index_dir = "tagindex"
const val galleries_index_dir = "galleriesindex"
const val max_node_size = 464
const val B = 16
const val compressed_nozomi_prefix = "n"

private const val INDEX_VERSION_TTL_MS = 10 * 60 * 1000L

/**
 * The version naming the b-tree index files, which hitomi republishes under a
 * new one whenever the index is rebuilt.
 *
 * Held onto because a single query walks the tree over many reads, which all
 * have to address the one snapshot. It is resolved again once it is
 * [INDEX_VERSION_TTL_MS] old, and again for each [Revalidate] however recently
 * it was resolved, so a refresh reads the index hitomi serves now rather than
 * the one it served when the app started.
 */
internal class IndexVersion(private val client: HitomiClient, private val name: String) {
    private val mutex = Mutex()
    private var value: String? = null
    private var resolvedAt = 0L
    private var resolvedUnder: Revalidate? = null

    suspend fun get(): String {
        val revalidate = coroutineContext[Revalidate.Key]

        return mutex.withLock {
            value?.takeIf {
                if (revalidate != null) revalidate === resolvedUnder
                else System.currentTimeMillis() - resolvedAt < INDEX_VERSION_TTL_MS
            } ?: client.getIndexVersion(name).also {
                value = it
                resolvedAt = System.currentTimeMillis()
                resolvedUnder = revalidate
            }
        }
    }
}

val tagIndexDomain = "tagindex.hitomi.la"

fun sha256(data: ByteArray): ByteArray {
    return MessageDigest.getInstance("SHA-256").digest(data)
}

@OptIn(ExperimentalUnsignedTypes::class)
fun hashTerm(term: String): UByteArray {
    return sha256(term.toByteArray()).toUByteArray().sliceArray(0 until 4)
}

fun sanitize(input: String): String {
    return input.replace(Regex("[/#]"), "")
}

suspend fun HitomiClient.getIndexVersion(name: String) =
    getText("$protocol//$domain/$name/version?_=${System.currentTimeMillis()}")

//search.js
suspend fun HitomiClient.getGalleryIDsForQuery(query: String, sortMode: SortMode): IntArray {
    val sanitizedQuery = query.replace("_", " ")

    val args = SearchArgs.fromQuery(sanitizedQuery)

    return if (args != null) {
        // Hitomi does not serve a nozomi file for a tag no gallery is tagged with.
        try {
            getGalleryIDsFromNozomi(args, sortMode)
        } catch (e: HitomiResponseException) {
            if (e.statusCode == HttpStatusCode.NotFound.value) IntArray(0) else throw e
        }
    } else {
        val revalidate = coroutineContext[Revalidate.Key] != null
        val cacheKey = "text:$sanitizedQuery"
        if (!revalidate) {
            nozomiCache.get(cacheKey)?.takeIf {
                System.nanoTime() - it.fetchedAtNs < NOZOMI_CACHE_TTL_NS
            }?.let { return if (sortMode == SortMode.RANDOM) it.ids.clone() else it.ids }
        }
        val key = hashTerm(sanitizedQuery)
        val field = "galleries"
        val version = galleriesIndexVersion.get()

        val node = getNodeAtAddress(field, 0, version)

        val data = bSearch(field, key, node, version)

        val ids = if (data != null) getGalleryIDsFromData(data, version) else IntArray(0)
        nozomiCache.put(cacheKey, HitomiClient.CachedIds(ids, System.nanoTime()))
        return if (sortMode == SortMode.RANDOM) ids.clone() else ids
    }
}

fun encodeSearchQueryForUrl(s: Char) =
    when (s) {
        ' ' -> "_"
        '/' -> "slash"
        '.' -> "dot"
        else -> s.toString()
    }

suspend fun HitomiClient.getSuggestionsForQuery(query: String): List<Suggestion> {
    query.replace('_', ' ').let {
        var field = "global"
        var term = it

        if (term.indexOf(':') > -1) {
            val sides = it.split(':', limit = 2)
            field = sides[0]
            term = sides[1]
        }

        val chars = term.map(::encodeSearchQueryForUrl)
        val url =
            "https://$tagIndexDomain/$field${if (chars.isNotEmpty()) "/${chars.joinToString("/")}" else ""}.json"

        val suggestions = json.parseToJsonElement(getText(url))

        return buildList {
            suggestions.jsonArray.forEach { suggestionRaw ->
                val suggestion = suggestionRaw.jsonArray
                if (suggestion.size < 3) {
                    return@forEach
                }
                val ns = suggestion[2].content ?: ""

                val tagname = sanitize(suggestion[0].content ?: return@forEach)
                val url = when (ns) {
                    "female", "male" -> "/tag/$ns:$tagname${separator}1$extension"
                    "language" -> "/index-$tagname${separator}1$extension"
                    else -> "/$ns/$tagname${separator}all${separator}1$extension"
                }

                add(
                    Suggestion(
                        suggestion[0].content ?: "",
                        suggestion[1].content?.toIntOrNull() ?: 0,
                        url,
                        ns
                    )
                )
            }
        }
    }
}

data class Suggestion(val s: String, val t: Int, val u: String, val n: String)

suspend fun HitomiClient.getSuggestionsFromData(field: String, data: Pair<Long, Int>): List<Suggestion> {
    val url = "$protocol//$domain/$index_dir/$field.${tagIndexVersion.get()}.data"
    val (offset, length) = data
    if (length > 10000 || length <= 0)
        throw Exception("length $length is too long")

    val inbuf = getURLAtRange(url, offset.until(offset + length))

    val suggestions = ArrayList<Suggestion>()

    val buffer = ByteBuffer
        .wrap(inbuf)
        .order(ByteOrder.BIG_ENDIAN)
    val numberOfSuggestions = buffer.int

    if (numberOfSuggestions > 100 || numberOfSuggestions <= 0)
        throw Exception("number of suggestions $numberOfSuggestions is too long")

    for (i in 0.until(numberOfSuggestions)) {
        var top = buffer.int

        val ns = inbuf.sliceArray(buffer.position().until(buffer.position() + top))
            .toString(charset("UTF-8"))
        buffer.position(buffer.position() + top)

        top = buffer.int

        val tag = inbuf.sliceArray(buffer.position().until(buffer.position() + top))
            .toString(charset("UTF-8"))
        buffer.position(buffer.position() + top)

        val count = buffer.int

        val tagname = sanitize(tag)
        val u =
            when (ns) {
                "female", "male" -> "/tag/$ns:$tagname${separator}1$extension"
                "language" -> "/index-$tagname${separator}1$extension"
                else -> "/$ns/$tagname${separator}all${separator}1$extension"
            }

        suggestions.add(Suggestion(tag, count, u, ns))
    }

    return suggestions
}

fun nozomiAddressFromArgs(args: SearchArgs, sortMode: SortMode) = when {
    sortMode.indexMode != SortMode.DATE_ADDED && sortMode != SortMode.RANDOM ->
        if (args.area == "all") "$protocol//$domain/$compressed_nozomi_prefix/${sortMode.orderBy}/${sortMode.orderByKey}-${args.language}$nozomiextension"
        else "$protocol//$domain/$compressed_nozomi_prefix/${args.area}/${sortMode.orderBy}/${sortMode.orderByKey}/${args.tag}-${args.language}$nozomiextension"

    args.area == "all" -> "$protocol//$domain/$compressed_nozomi_prefix/${args.tag}-${args.language}$nozomiextension"
    else -> "$protocol//$domain/$compressed_nozomi_prefix/${args.area}/${args.tag}-${args.language}$nozomiextension"
}

private const val NOZOMI_CACHE_TTL_NS = 120_000_000_000L

suspend fun HitomiClient.getGalleryIDsFromNozomi(args: SearchArgs, sortMode: SortMode): IntArray {
    val nozomiAddress = nozomiAddressFromArgs(args, sortMode)
    val revalidate = coroutineContext[Revalidate.Key] != null
    if (!revalidate) {
        nozomiCache.get(nozomiAddress)?.takeIf {
            System.nanoTime() - it.fetchedAtNs < NOZOMI_CACHE_TTL_NS
        }?.let { return if (sortMode == SortMode.RANDOM) it.ids.clone() else it.ids }
    }

    val bytes = getBytes(nozomiAddress)

    val count = bytes.size / Int.SIZE_BYTES
    val ids = IntArray(count)
    ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN).asIntBuffer().get(ids)
    nozomiCache.put(nozomiAddress, HitomiClient.CachedIds(ids, System.nanoTime()))
    logLargeIdList(if (args.area == "all") "index" else args.area, ids.size)
    return if (sortMode == SortMode.RANDOM) ids.clone() else ids
}

private const val LARGE_ID_LIST = 10_000

private fun logLargeIdList(source: String?, size: Int) {
    if (size >= LARGE_ID_LIST) Crashlytics.log("fetched $size ids from $source, ${heapUsage()}")
}

suspend fun HitomiClient.getGalleryIDsFromData(
    data: Pair<Long, Int>,
    pinnedVersion: String? = null,
): IntArray {
    val version = pinnedVersion ?: galleriesIndexVersion.get()
    val url = "$protocol//$domain/$galleries_index_dir/galleries.$version.data"
    val (offset, length) = data
    if (offset < 0L || length > 100000000 || length <= 0)
        throw Exception("length $length is too long")

    val inbuf = getURLAtRange(url, offset.until(offset + length))
    if (inbuf.size < 4)
        throw Exception("inbuf too short: ${inbuf.size}")

    val buffer = ByteBuffer
        .wrap(inbuf)
        .order(ByteOrder.BIG_ENDIAN)

    val numberOfGalleryIDs = buffer.int

    val expectedLength = numberOfGalleryIDs.toLong() * 4L + 4L

    if (numberOfGalleryIDs > 10000000 || numberOfGalleryIDs <= 0)
        throw Exception("number_of_galleryids $numberOfGalleryIDs is too long")
    else if (inbuf.size.toLong() != expectedLength)
        throw Exception("inbuf.byteLength ${inbuf.size} != expected_length $expectedLength")

    val ids = IntArray(numberOfGalleryIDs)
    buffer.asIntBuffer().get(ids)
    return ids.also {
        logLargeIdList("text search", it.size)
    }
}

suspend fun HitomiClient.getNodeAtAddress(
    field: String,
    address: Long,
    pinnedVersion: String? = null,
): Node {
    if (address < 0L) throw Exception("invalid negative node address: $address")
    val url =
        when (field) {
            "galleries" -> "$protocol//$domain/$galleries_index_dir/galleries.${pinnedVersion ?: galleriesIndexVersion.get()}.index"
            "languages" -> "$protocol//$domain/$galleries_index_dir/languages.${pinnedVersion ?: galleriesIndexVersion.get()}.index"
            "nozomiurl" -> "$protocol//$domain/$galleries_index_dir/nozomiurl.${pinnedVersion ?: galleriesIndexVersion.get()}.index"
            else -> "$protocol//$domain/$index_dir/$field.${pinnedVersion ?: tagIndexVersion.get()}.index"
        }

    val nodedata = getURLAtRange(url, address.until(address + max_node_size))

    return decodeNode(nodedata)
}

suspend fun HitomiClient.getURLAtRange(url: String, range: LongRange): ByteArray =
    getBytes(url, range)

@OptIn(ExperimentalUnsignedTypes::class)
data class Node(
    val keys: List<UByteArray>,
    val datas: List<Pair<Long, Int>>,
    val subNodeAddresses: List<Long>
)

@OptIn(ExperimentalUnsignedTypes::class)
fun decodeNode(data: ByteArray): Node {
    val buffer = ByteBuffer
        .wrap(data)
        .order(ByteOrder.BIG_ENDIAN)

    val uData = data.toUByteArray()
    if (buffer.remaining() < 4) throw Exception("corrupt b-tree node: missing key count")
    val numberOfKeys = buffer.int
    if (numberOfKeys < 0 || numberOfKeys > B) throw Exception("corrupt b-tree node: invalid key count $numberOfKeys")
    val keys = ArrayList<UByteArray>(numberOfKeys)

    for (i in 0.until(numberOfKeys)) {
        if (buffer.remaining() < 4) throw Exception("corrupt b-tree node: truncated keySize")
        val keySize = buffer.int

        if (keySize <= 0 || keySize > 32 || buffer.remaining() < keySize)
            throw Exception("fatal: invalid keySize $keySize")

        keys.add(uData.sliceArray(buffer.position().until(buffer.position() + keySize)))
        buffer.position(buffer.position() + keySize)
    }

    if (buffer.remaining() < 4) throw Exception("corrupt b-tree node: missing data count")
    val numberOfDatas = buffer.int
    if (numberOfDatas < 0 || numberOfDatas > B) throw Exception("corrupt b-tree node: invalid data count $numberOfDatas")
    val datas = ArrayList<Pair<Long, Int>>(numberOfDatas)

    for (i in 0.until(numberOfDatas)) {
        if (buffer.remaining() < 12) throw Exception("corrupt b-tree node: truncated data entry")
        val offset = buffer.long
        val length = buffer.int

        datas.add(Pair(offset, length))
    }

    val numberOfSubNodeAddresses = B + 1
    val subNodeAddresses = ArrayList<Long>(numberOfSubNodeAddresses)

    for (i in 0.until(numberOfSubNodeAddresses)) {
        if (buffer.remaining() < 8) throw Exception("corrupt b-tree node: truncated subNodeAddress")
        val subNodeAddress = buffer.long
        subNodeAddresses.add(subNodeAddress)
    }

    return Node(keys, datas, subNodeAddresses)
}

@OptIn(ExperimentalUnsignedTypes::class)
suspend fun HitomiClient.bSearch(
    field: String,
    key: UByteArray,
    node: Node,
    pinnedVersion: String? = null,
    depth: Int = 0,
    visited: MutableSet<Long> = HashSet(),
): Pair<Long, Int>? {
    if (depth > 16) return null

    fun compareArrayBuffers(dv1: UByteArray, dv2: UByteArray): Int {
        val top = min(dv1.size, dv2.size)

        for (i in 0.until(top)) {
            if (dv1[i] < dv2[i])
                return -1
            else if (dv1[i] > dv2[i])
                return 1
        }

        return 0
    }

    fun locateKey(key: UByteArray, node: Node): Pair<Boolean, Int> {
        for (i in node.keys.indices) {
            val cmpResult = compareArrayBuffers(key, node.keys[i])

            if (cmpResult <= 0)
                return Pair(cmpResult == 0, i)
        }

        return Pair(false, node.keys.size)
    }

    fun isLeaf(node: Node): Boolean {
        for (subnode in node.subNodeAddresses)
            if (subnode != 0L)
                return false

        return true
    }

    if (node.keys.isEmpty())
        return null

    val (there, where) = locateKey(key, node)
    if (there)
        return node.datas.getOrNull(where)
    else if (isLeaf(node))
        return null

    val nextAddr = node.subNodeAddresses.getOrNull(where) ?: return null
    if (nextAddr <= 0L || !visited.add(nextAddr))
        return null

    val nextNode = getNodeAtAddress(field, nextAddr, pinnedVersion)
    return bSearch(field, key, nextNode, pinnedVersion, depth + 1, visited)
}