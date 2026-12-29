package app.hitomi.integration

import android.net.Uri
import android.os.SystemClock
import android.util.Log
import android.util.Pair
import app.hitomi.EhApplication
import app.hitomi.client.EhUtils
import app.hitomi.client.data.*
import app.hitomi.client.parser.GalleryListParser
import app.hitomi.client.parser.GalleryPageParser
import app.hitomi.spider.SpiderInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import app.hitomi.engine.bridge.HitomiData
import app.hitomi.engine.hitomi.galleryPage
import app.hitomi.engine.hitomi.GalleryInfo as PupilGallery

/** 把 Pupil 数据映射成 Eh 原界面要求的模型，不改变布局或视觉参数。 */
object HitomiBridge {
    // 仅用于 Eh 内部导航模型，图片和详情不会向 EH 请求这个占位令牌。
    const val TOKEN = "0000000000"
    @JvmStatic fun previewPageUrl(id: Int, index: Int) = "https://e-hentai.org/s/$TOKEN/$id-${index + 1}"
    @JvmStatic fun enabled() = true
    private fun context() = EhApplication.getInstance()
    fun interface PagePreview {
        fun show(result: GalleryListParser.Result)
    }

    private fun decodePathSegment(raw: String): String =
        runCatching { java.net.URLDecoder.decode(raw, "UTF-8") }.getOrDefault(raw)

    internal fun parsePathRoute(uri: Uri): kotlin.Pair<String?, Int?> {
        val encodedPath = uri.encodedPath ?: return null to null
        val prefix = when {
            encodedPath.startsWith("/tag/") -> "/tag/"
            encodedPath.startsWith("/uploader/") -> "/uploader/"
            else -> return null to null
        }
        val remainder = encodedPath.removePrefix(prefix).trim('/')
        if (remainder.isEmpty()) return null to null
        val slash = remainder.lastIndexOf('/')
        val (encodedKeyword, pathPage) = if (slash > 0) {
            val maybePage = remainder.substring(slash + 1).toIntOrNull()
            if (maybePage != null) {
                remainder.substring(0, slash) to maybePage
            } else {
                remainder to null
            }
        } else {
            remainder to null
        }
        val decoded = decodePathSegment(encodedKeyword)
        val query = if (prefix == "/uploader/") {
            HitomiData.serializeTag("artist:$decoded")
        } else {
            HitomiData.serializeTag(decoded)
        }
        return query to pathPage
    }

    @JvmStatic fun fillGalleryList(galleryInfoList: List<GalleryInfo>): List<GalleryInfo> = runBlocking(Dispatchers.IO) {
        for (gi in galleryInfoList) {
            val id = gi.gid.toInt()
            if (id <= 0) continue
            val info = runCatching {
                withTimeoutOrNull(20_000) { HitomiData.loadInfo(context(), id) }
            }.getOrNull() ?: continue
            val cover = info.files.firstOrNull()?.let { file ->
                runCatching {
                    withTimeoutOrNull(8_000) { HitomiData.thumbnailUrl(id, file, false) }
                }.getOrNull()
            }
            fill(gi, id, info, cover)
        }
        galleryInfoList
    }

    @JvmStatic fun prefetch(url: String, mode: Int) {
        if (mode == 5) return
        val uri = Uri.parse(url)
        val (pathQuery, pathPage) = parsePathRoute(uri)
        val query = uri.getQueryParameter("pupil_query") ?: pathQuery
        val raw = uri.getQueryParameter("f_search")
        val relatedId = uri.getQueryParameter("related")?.toIntOrNull()
        if (relatedId != null) return
        val requestedPage = uri.getQueryParameter("page")?.toIntOrNull() ?: pathPage ?: 0
        val count = HitomiData.perPage()
        val page = HitomiData.peekCachedPage(query, raw, mode == 3, requestedPage, count) ?: return
        HitomiData.prefetchGalleryInfos(context(), page.ids, limit = count)
    }

    @JvmStatic fun list(
        url: String, mode: Int, refresh: Boolean, preview: PagePreview?,
    ): GalleryListParser.Result = runBlocking(Dispatchers.IO) {
        val started = SystemClock.elapsedRealtime()
        val uri = Uri.parse(url)
        val (pathQuery, pathPage) = parsePathRoute(uri)
        val query = uri.getQueryParameter("pupil_query") ?: pathQuery
        val raw = uri.getQueryParameter("f_search")
        val relatedId = uri.getQueryParameter("related")?.toIntOrNull()
        val count = HitomiData.perPage()
        val requestedPage = uri.getQueryParameter("page")?.toIntOrNull() ?: pathPage ?: 0
        val ggDeferred = if (mode != 5 || query != null) {
            async {
                try {
                    HitomiData.thumbnailSnapshot()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
            }
        } else null
        val page = when {
            relatedId != null -> HitomiData.loadInfo(context(), relatedId).related.toIntArray().galleryPage(requestedPage, count)
            mode == 5 && query == null -> IntArray(0).galleryPage(requestedPage, count)
            else -> HitomiData.searchPage(query, raw, mode == 3, requestedPage, count, refresh)
        }
        val indexed = SystemClock.elapsedRealtime()
        fun result(rows: List<GalleryInfo>) = GalleryListParser.Result().apply {
            pages = page.pageCount
            nextPage = page.index + 1
            resultCount = page.totalItems.toString()
            galleryInfoList = rows
        }
        val pending = if (preview == null) emptyList() else page.ids.map { id ->
            GalleryInfo().apply {
                gid = id.toLong()
                pendingLoad = true
            }
        }
        var reportedFirstResults = false
        val rows = HitomiData.loadPage<GalleryInfo>(context(), page.ids, preview?.let { sink ->
            { snapshot ->
                if (!reportedFirstResults) {
                    reportedFirstResults = true
                    Log.d("HitomiListLoad", "index=${indexed - started}ms firstRows=${SystemClock.elapsedRealtime() - started}ms")
                }
                sink.show(result(snapshot.mapIndexed { index, row -> row ?: pending[index] }))
            }
        }) { id, info ->
            GalleryInfo().also { target ->
                if (info != null) {
                    val file = info.files.firstOrNull()
                    val cover = if (file == null) null else try {
                        if (ggDeferred != null) {
                            ggDeferred.await()?.let { snap -> HitomiData.thumbnailUrl(snap, file, false) }
                        } else {
                            withTimeoutOrNull(8_000) { HitomiData.thumbnailUrl(id, file, false) }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        null
                    }
                    fill(target, id, info, cover)
                } else {
                    target.gid = id.toLong()
                    target.token = TOKEN
                    target.title = "作品 #$id · 加载失败，点按重试"
                    target.rating = -1f
                }
            }
        }
        Log.d("HitomiListLoad", "index=${indexed - started}ms fullPage=${SystemClock.elapsedRealtime() - started}ms rows=${rows.size}")
        result(rows).also { ggDeferred?.cancel() }
    }
    private fun fill(target: GalleryInfo, id: Int, data: PupilGallery, cover: String?) {
        target.gid = id.toLong(); target.token = TOKEN
        target.title = data.title; target.titleJpn = data.japanese_title
        target.category = EhUtils.getCategory(data.type)
        target.posted = data.date; target.uploader = data.artists.orEmpty().joinToString(" / ") { it.artist }
        target.pages = data.files.size; target.rating = -1f
        target.simpleLanguage = data.language.orEmpty()
        data.files.firstOrNull()?.let { image ->
            target.thumb = cover
            target.thumbWidth = image.width; target.thumbHeight = image.height
        }
        target.tgList = ArrayList(data.tags.orEmpty().map { tag ->
            when { !tag.female.isNullOrEmpty() -> "female:${tag.tag}"; !tag.male.isNullOrEmpty() -> "male:${tag.tag}"; else -> "tag:${tag.tag}" }
        })
        target.simpleTags = target.tgList?.toTypedArray()
        target.favoriteSlot = if (HitomiData.isFavorite(id)) -1 else -2
    }
    private fun id(url: String): Int = Regex("/g/(\\d+)/").find(url)?.groupValues?.get(1)?.toInt()
        ?: Regex("/(\\d+)\\.html").find(url)?.groupValues?.get(1)?.toInt()
        ?: error("无法识别作品地址")
    @JvmStatic fun detail(url: String): GalleryDetail = runBlocking(Dispatchers.IO) {
        val id = id(url)
        val data = HitomiData.loadInfo(context(), id)
        val ggSnapshot = if (data.files.isNotEmpty()) HitomiData.thumbnailSnapshot() else null
        val cover = data.files.firstOrNull()?.let { file ->
            ggSnapshot?.let { HitomiData.thumbnailUrl(it, file, false) }
        }
        GalleryDetail().apply {
            fill(this, id, data, cover)
            language = data.language.orEmpty(); size = null; visible = "Hitomi"
            previewPages = if (data.files.isEmpty()) 0 else (data.files.size - 1) / 40 + 1
            previewSet = previews(id, data, 0, ggSnapshot)
            comments = GalleryCommentList(emptyArray(), false)
            isFavorited = HitomiData.isFavorite(id)
            newVersions = data.languages.filter { it.galleryid != id.toString() }.map { version ->
                NewVersion().apply { versionName = version.language_localname; versionUrl = "https://hitomi.la/g/${version.galleryid}/$TOKEN/" }
            }.toTypedArray().takeIf { it.isNotEmpty() }
            val groups = linkedMapOf<String, List<String>>()
            groups["artist"] = data.artists.orEmpty().map { it.artist }
            groups["group"] = data.groups.orEmpty().map { it.group }
            groups["parody"] = data.parodys.orEmpty().map { it.parody }
            groups["character"] = data.characters.orEmpty().map { it.character }
            groups["language"] = listOfNotNull(data.language)
            groups["female"] = data.tags.orEmpty().filter { !it.female.isNullOrEmpty() }.map { it.tag }
            groups["male"] = data.tags.orEmpty().filter { !it.male.isNullOrEmpty() }.map { it.tag }
            groups["other"] = data.tags.orEmpty().filter { it.female.isNullOrEmpty() && it.male.isNullOrEmpty() }.map { it.tag }
            tags = groups.filterValues { it.isNotEmpty() }.map { (name, values) -> GalleryTagGroup().apply { groupName = name; values.forEach(::addTag) } }.toTypedArray()
        }
    }
    private fun previews(id: Int, data: PupilGallery, page: Int, ggSnapshot: app.hitomi.engine.hitomi.Gg.Snapshot?) = LargePreviewSet().apply {
        val from = (page * 40).coerceAtMost(data.files.size)
        val snap = ggSnapshot ?: return@apply
        for (index in from until (from + 40).coerceAtMost(data.files.size)) {
            addItem(index, HitomiData.thumbnailUrl(snap, data.files[index], true), previewPageUrl(id, index))
        }
    }
    @JvmStatic fun preview(url: String): Pair<PreviewSet, Int> = runBlocking(Dispatchers.IO) {
        val id = id(url)
        val data = HitomiData.loadInfo(context(), id)
        val page = Uri.parse(url).getQueryParameter("p")?.toIntOrNull() ?: 0
        val ggSnapshot = if (data.files.isNotEmpty()) HitomiData.thumbnailSnapshot() else null
        Pair.create(previews(id, data, page, ggSnapshot), if (data.files.isEmpty()) 0 else (data.files.size - 1) / 40 + 1)
    }
    @JvmStatic fun spider(gallery: GalleryInfo): SpiderInfo {
        val data = HitomiData.info(context(), gallery.gid.toInt())
        HitomiData.visit(gallery.gid.toInt())
        return SpiderInfo().apply {
            gid = gallery.gid; token = gallery.token; pages = data.files.size
            previewPerPage = 40; previewPages = if (pages == 0) 0 else (pages - 1) / 40 + 1
            pTokenMap = android.util.SparseArray(pages)
            for (index in 0 until pages) pTokenMap.put(index, TOKEN)
        }
    }
    @JvmStatic fun page(url: String, gid: Long): GalleryPageParser.Result {
        val number = Uri.parse(url).lastPathSegment.orEmpty().substringAfterLast('-').toInt()
        return GalleryPageParser.Result().apply { imageUrl = HitomiData.imageUrl(context(), gid.toInt(), number - 1) }
    }
}
