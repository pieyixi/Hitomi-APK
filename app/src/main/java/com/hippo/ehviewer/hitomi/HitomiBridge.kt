package com.hippo.ehviewer.hitomi

import android.net.Uri
import android.os.SystemClock
import android.util.Log
import android.util.Pair
import com.hippo.ehviewer.EhApplication
import com.hippo.ehviewer.client.EhUtils
import com.hippo.ehviewer.client.data.*
import com.hippo.ehviewer.client.parser.GalleryListParser
import com.hippo.ehviewer.client.parser.GalleryPageParser
import com.hippo.ehviewer.spider.SpiderInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import xyz.quaver.pupil.bridge.PupilData
import xyz.quaver.pupil.hitomi.galleryPage
import xyz.quaver.pupil.hitomi.GalleryInfo as PupilGallery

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

    @JvmStatic fun list(
        url: String, mode: Int, refresh: Boolean, preview: PagePreview?,
    ): GalleryListParser.Result = runBlocking(Dispatchers.IO) {
        val started = SystemClock.elapsedRealtime()
        val uri = Uri.parse(url)
        val query = uri.getQueryParameter("pupil_query") ?: if (uri.path?.startsWith("/tag/") == true) PupilData.serializeTag(uri.path!!.removePrefix("/tag/")) else null
        val raw = uri.getQueryParameter("f_search")
        val relatedId = uri.getQueryParameter("related")?.toIntOrNull()
        val count = PupilData.perPage()
        val requestedPage = uri.getQueryParameter("page")?.toIntOrNull() ?: 0
        val routing = if (preview != null && requestedPage == 0 && relatedId == null &&
            query == null && raw.isNullOrBlank() && mode != 5
        ) launch { PupilData.prepareThumbnailRouting() } else null
        val page = when {
            relatedId != null -> PupilData.loadInfo(context(), relatedId).related.toIntArray().galleryPage(requestedPage, count)
            mode == 5 && query == null -> IntArray(0).galleryPage(requestedPage, count)
            else -> PupilData.searchPage(query, raw, mode == 3, requestedPage, count, refresh)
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
        val rows = PupilData.loadPage<GalleryInfo>(context(), page.ids, preview?.let { sink ->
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
                        withTimeoutOrNull(8_000) { PupilData.thumbnailUrl(id, file, false) }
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
        result(rows).also { routing?.cancel() }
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
        target.favoriteSlot = if (PupilData.isFavorite(id)) -1 else -2
    }
    private fun id(url: String): Int = Regex("/g/(\\d+)/").find(url)?.groupValues?.get(1)?.toInt()
        ?: Regex("/(\\d+)\\.html").find(url)?.groupValues?.get(1)?.toInt()
        ?: error("无法识别作品地址")
    @JvmStatic fun detail(url: String): GalleryDetail {
        val id = id(url); val data = PupilData.info(context(), id)
        return GalleryDetail().apply {
            fill(this, id, data, data.files.firstOrNull()?.let { PupilData.thumbnail(id, it, false) })
            language = data.language.orEmpty(); size = null; visible = "Hitomi"
            previewPages = if (data.files.isEmpty()) 0 else (data.files.size - 1) / 40 + 1
            previewSet = previews(id, data, 0)
            comments = GalleryCommentList(emptyArray(), false)
            isFavorited = PupilData.isFavorite(id)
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
    private fun previews(id: Int, data: PupilGallery, page: Int) = LargePreviewSet().apply {
        val from = (page * 40).coerceAtMost(data.files.size)
        for (index in from until (from + 40).coerceAtMost(data.files.size)) {
            addItem(index, PupilData.thumbnail(id, data.files[index], true), previewPageUrl(id, index))
        }
    }
    @JvmStatic fun preview(url: String): Pair<PreviewSet, Int> {
        val id = id(url); val data = PupilData.info(context(), id)
        val page = Uri.parse(url).getQueryParameter("p")?.toIntOrNull() ?: 0
        return Pair.create(previews(id, data, page), if (data.files.isEmpty()) 0 else (data.files.size - 1) / 40 + 1)
    }
    @JvmStatic fun spider(gallery: GalleryInfo): SpiderInfo {
        val data = PupilData.info(context(), gallery.gid.toInt())
        PupilData.visit(gallery.gid.toInt())
        return SpiderInfo().apply {
            gid = gallery.gid; token = gallery.token; pages = data.files.size
            previewPerPage = 40; previewPages = if (pages == 0) 0 else (pages - 1) / 40 + 1
            pTokenMap = android.util.SparseArray(pages)
            for (index in 0 until pages) pTokenMap.put(index, TOKEN)
        }
    }
    @JvmStatic fun page(url: String, gid: Long): GalleryPageParser.Result {
        val number = Uri.parse(url).lastPathSegment.orEmpty().substringAfterLast('-').toInt()
        return GalleryPageParser.Result().apply { imageUrl = PupilData.imageUrl(context(), gid.toInt(), number - 1) }
    }
}
