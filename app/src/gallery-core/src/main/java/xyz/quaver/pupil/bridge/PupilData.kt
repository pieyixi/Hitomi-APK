package xyz.quaver.pupil.bridge

import android.content.Context
import androidx.collection.LruCache
import kotlinx.coroutines.*
import kotlinx.serialization.json.Json
import kotlinx.serialization.builtins.serializer
import xyz.quaver.pupil.*
import xyz.quaver.pupil.hitomi.*
import xyz.quaver.pupil.util.DefaultQuery
import xyz.quaver.pupil.util.downloader.Cache
import java.io.File
import kotlin.coroutines.EmptyCoroutineContext
import java.util.concurrent.atomic.AtomicLong

object PupilData {
    /** 新启动只重置临时搜索；历史、收藏、书签和默认筛选由各自存储保留。 */
    @JvmStatic fun beginSearchSession() {
        searchState.set(searchState.state.copy(query = null, page = 1,
            firstVisibleItemIndex = 0, firstVisibleItemScrollOffset = 0, searchBarOffset = 0))
    }
    @JvmStatic fun languageLabel(code: String?): String = when (code?.lowercase()) {
        "japanese" -> "日语"; "chinese" -> "中文"; "english" -> "英语"
        else -> code.orEmpty()
    }

    @JvmStatic var nativeMainActivity: String? = null
    private val nativeHttp by lazy {
        originalOkHttpClient().newBuilder().addInterceptor { chain ->
            val request = chain.request().newBuilder()
                .header("Referer", "https://hitomi.la/")
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/94.0.4606.81 Safari/537.36")
                .build()
            chain.proceed(request)
        }.build()
    }
    @JvmStatic fun httpClient() = nativeHttp
    private data class CachedIds(val ids: IntArray, val generation: Long, val fetchedAt: Long)
    private val indexCache = object : LruCache<String, CachedIds>(12 * 1024 * 1024) {
        override fun sizeOf(key: String, value: CachedIds) = (value.ids.size * Int.SIZE_BYTES).coerceAtLeast(256)
    }
    private val generation = AtomicLong()

    @JvmStatic fun queryLabel(serialized: String?): String = serialized?.let {
        runCatching { Json.decodeFromString<SearchQuery>(it).toQueryText() ?: "组合搜索" }.getOrDefault("")
    }.orEmpty()

    suspend fun searchPage(
        serialized: String?, text: String?, popular: Boolean, page: Int, pageSize: Int, refresh: Boolean,
    ): GalleryIdPage {
        val sort = if (popular) SortMode.POPULAR_TODAY else searchState.state.sortMode
        return ids(serialized, text, sort.indexMode, refresh).galleryPage(page, pageSize, sort.isAscending)
    }

    private fun SearchQuery.usesFavoriteArtists(): Boolean = when (this) {
        is SearchQuery.FavoriteArtists -> true
        is SearchQuery.And -> queries.any { it.usesFavoriteArtists() }
        is SearchQuery.Or -> queries.any { it.usesFavoriteArtists() }
        is SearchQuery.Not -> query.usesFavoriteArtists()
        else -> false
    }

    private suspend fun ids(serialized: String?, text: String?, sort: SortMode, refresh: Boolean): IntArray {
        val query = DefaultQuery.apply(serialized?.let { Json.decodeFromString<SearchQuery>(it) } ?: text?.let(::parseQueryText))
        val readLaterKey = if (query?.usesReadLater() == true) xyz.quaver.pupil.readLater.items else ""
        val favoriteTagsKey = if (query?.usesFavoriteArtists() == true) favoriteTags.items else ""
        val key = "${query?.let { Json.encodeToString(SearchQuery.serializer(), it) }}|$sort|$readLaterKey|$favoriteTagsKey"
        val loadingGeneration = generation.get()
        if (!refresh) {
            indexCache.get(key)?.takeIf {
                it.generation == loadingGeneration && System.nanoTime() - it.fetchedAt < 120_000_000_000L
            }?.let { return it.ids }
        }
        val ids = withContext(if (refresh) Revalidate() else EmptyCoroutineContext) {
            query?.let { hitomiClient.evaluate(it, sort) }
                ?: hitomiClient.getGalleryIDsFromNozomi(SearchArgs("all", "index", "all"), sort)
        }
        currentCoroutineContext().ensureActive()
        if (generation.get() == loadingGeneration) {
            indexCache.put(key, CachedIds(ids, loadingGeneration, System.nanoTime()))
        }
        return ids
    }
    @JvmStatic fun invalidate() { generation.incrementAndGet() }
    @JvmStatic fun serializeTag(ehTag: String): String {
        val namespace = ehTag.substringBefore(':', "tag").let { when (it) { "parody" -> "series"; "other" -> "tag"; else -> it } }
        val value = ehTag.substringAfter(':', ehTag).trim().trim('"').replace('_', ' ')
        return Json.encodeToString(SearchQuery.serializer(), SearchQuery.Tag(namespace, value))
    }
    @JvmStatic fun serializeText(value: String?): String? = value?.let(::parseQueryText)?.let { Json.encodeToString(SearchQuery.serializer(), it) }
    @JvmStatic fun perPage() = settings.value.perPage.coerceAtLeast(1)
    @JvmStatic fun setPerPage(count: Int) { settings.update { it.copy(perPage = count.coerceIn(1, 100)) }; invalidate() }
    @JvmStatic fun simplifiedSearch() = settings.value.simplifiedSearch
    @JvmStatic fun translationLanguage() = settings.value.tagTranslation
    @JvmStatic fun translationLanguages() = xyz.quaver.pupil.util.getAvailableLanguages().toTypedArray()
    @JvmStatic fun setTranslationLanguage(value: String) {
        settings.update { it.copy(tagTranslation = value) }
        xyz.quaver.pupil.util.updateTranslations()
    }
    @JvmStatic fun maxRequests() = settings.value.maxConcurrentDownload
    @JvmStatic fun setMaxRequests(value: Int) {
        require(value in 0..128)
        settings.update { it.copy(maxConcurrentDownload = value) }; setMaxConcurrentRequests(value)
    }
    @JvmStatic fun useProxy(selector: java.net.ProxySelector) = useNativeProxy(selector)
    @JvmStatic fun proxyUsername() = settings.value.proxy.username.orEmpty()
    @JvmStatic fun proxyPassword() = settings.value.proxy.password.orEmpty()
    @JvmStatic fun setProxyCredentials(username: String, password: String) {
        val value = settings.value.proxy.copy(username = username, password = password)
        settings.update { it.copy(proxy = value) }; setProxy(value)
    }
    @JvmStatic fun setSimplifiedSearch(value: Boolean) { settings.update { it.copy(simplifiedSearch = value) } }
    private fun queryTag(value: String) = Json.decodeFromString<SearchQuery>(serializeTag(value)) as SearchQuery.Tag
    private fun storedTag(value: String) = queryTag(value).let { xyz.quaver.pupil.types.Tag.parseNamespaced("${it.namespace}:${it.tag}") }
    @JvmStatic fun isFavoriteTag(value: String) = favoriteTags.contains(storedTag(value))
    @JvmStatic fun toggleFavoriteTag(value: String) {
        val tag = storedTag(value)
        if (favoriteTags.contains(tag)) favoriteTags.remove(tag) else favoriteTags.add(tag)
        invalidate()
    }
    @JvmStatic fun isBannedTag(value: String) = DefaultQuery.isBanned(queryTag(value))
    @JvmStatic fun toggleBannedTag(value: String) {
        val tag = queryTag(value)
        if (DefaultQuery.isBanned(tag)) DefaultQuery.unban(tag) else DefaultQuery.ban(tag)
        invalidate()
    }
    @JvmStatic fun sortName() = searchState.state.sortMode.name
    @JvmStatic fun defaultQuerySignature() = DefaultQuery.signature
    @JvmStatic fun restoreSearchSettings(sort: String, count: Int, defaults: String?) {
        runCatching { SortMode.valueOf(sort) }.getOrNull()?.let { selected -> searchState.set(searchState.state.copy(sortMode = selected)) }
        settings.update { it.copy(perPage = count.coerceIn(1, 100)) }
        if (defaults != null) xyz.quaver.pupil.util.Preferences["default_query"] = defaults
        invalidate()
    }
    @JvmStatic fun translate(value: String): String {
        val ns = value.substringBefore(':', "language")
        val tag = value.substringAfter(':')
        if (ns == "language" && tag in setOf("japanese", "chinese", "english")) {
            return languageLabel(tag)
        }
        return xyz.quaver.pupil.util.translations[tag] ?: tag
    }
    suspend fun loadInfo(context: Context, id: Int): GalleryInfo = Cache.getInstance(context, id).getGalleryInfo()

    @JvmStatic fun info(context: Context, id: Int): GalleryInfo = runBlocking(Dispatchers.IO) {
        loadInfo(context, id)
    }
    suspend fun <T : Any> loadPage(
        context: Context, ids: IntArray, partial: ((List<T?>) -> Unit)?,
        map: suspend (Int, GalleryInfo?) -> T,
    ): List<T> = loadOrderedPage(ids, partial) { id ->
        val info = try {
            withTimeoutOrNull(20_000) { Cache.getInstance(context, id).getGalleryInfo() }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        map(id, info)
    }

    suspend fun thumbnailUrl(id: Int, image: GalleryFiles, small: Boolean): String =
        hitomiClient.urlFromUrlFromHash(id, image, if (small) "webpsmalltn" else "webpbigtn", "webp", "tn")

    suspend fun prepareThumbnailRouting() {
        try {
            hitomiClient.gg.b()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // A speculative request must not fail the list. The actual cover can retry.
        }
    }

    @JvmStatic fun thumbnail(id: Int, image: GalleryFiles, small: Boolean): String = runBlocking(Dispatchers.IO) {
        thumbnailUrl(id, image, small)
    }
    @JvmStatic fun image(context: Context, id: Int, index: Int): File = runBlocking(Dispatchers.IO) {
        val directory = File(context.cacheDir, "eh-reader/$id").apply { mkdirs() }
        val target = File(directory, "$index.webp")
        if (target.exists() && target.length() > 0) return@runBlocking target
        val data = info(context, id)
        val url = hitomiClient.imageUrlFromImage(id, data.files[index], false)
        val bytes = hitomiClient.getImage(url)
        val temporary = File.createTempFile("$index-", ".part", directory)
        try {
            temporary.writeBytes(bytes)
            if (!temporary.renameTo(target)) {
                if (target.exists() && target.length() > 0) {
                    temporary.delete()
                } else {
                    error("不能保存图片缓存")
                }
            }
        } catch (error: Throwable) {
            temporary.delete()
            throw error
        }
        target
    }
    @JvmStatic fun imageUrl(context: Context, id: Int, index: Int): String = runBlocking(Dispatchers.IO) {
        val data = info(context, id)
        hitomiClient.imageUrlFromImage(id, data.files[index], false)
    }
    private val favoriteChanges = java.util.concurrent.atomic.AtomicLong()
    @JvmStatic fun favoriteRevision(): Long = favoriteChanges.get()
    @JvmStatic fun favorite(id: Int, add: Boolean) {
        if (add) favorites.add(id) else favorites.remove(id)
        favoriteChanges.incrementAndGet()
    }
    @JvmStatic fun isFavorite(id: Int) = favorites.items.contains(id)
    @JvmStatic fun visit(id: Int) { histories.add(id) }
    @JvmStatic fun readLater(id: Int, add: Boolean) { if (add) xyz.quaver.pupil.readLater.add(id) else xyz.quaver.pupil.readLater.remove(id) }
    @JvmStatic fun isReadLater(id: Int) = xyz.quaver.pupil.readLater.items.contains(id)
    @JvmStatic fun exportSearchData(): String = Json.encodeToString(SearchBackup.serializer(), SearchBackup(
        perPage = perPage(), simplifiedSearch = simplifiedSearch(), tagTranslation = translationLanguage(), maxRequests = maxRequests(),
        defaults = Json.decodeFromString(DefaultQuery.signature), favoriteTags = favoriteTags.items,
        readLater = xyz.quaver.pupil.readLater.items, histories = histories.items, searchHistory = searchHistory.items,
        watches = watchlist.items, query = searchState.state.query, sort = searchState.state.sortMode,
    ))
    @JvmStatic fun validateSearchData(value: String) { SearchBackup.decode(value) }
    @JvmStatic fun importSearchData(value: String) {
        val data = SearchBackup.decode(value)
        settings.update { it.copy(perPage = data.perPage, simplifiedSearch = data.simplifiedSearch, tagTranslation = data.tagTranslation, maxConcurrentDownload = data.maxRequests) }
        xyz.quaver.pupil.util.Preferences["default_query"] = Json.encodeToString(kotlinx.serialization.builtins.ListSerializer(String.serializer()), data.defaults)
        favoriteTags.addAll(data.favoriteTags); xyz.quaver.pupil.readLater.addAll(data.readLater)
        histories.addAll(data.histories); searchHistory.addAll(data.searchHistory)
        for (watch in data.watches) if (!watchlist.contains(watch.query)) { watchlist.toggle(watch.query); watchlist.set(watch) }
        searchState.set(searchState.state.copy(query = data.query, sortMode = data.sort, page = 1))
        setMaxConcurrentRequests(data.maxRequests); xyz.quaver.pupil.util.updateTranslations(); invalidate()
    }
}
