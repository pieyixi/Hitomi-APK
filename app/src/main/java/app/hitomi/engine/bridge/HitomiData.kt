package app.hitomi.engine.bridge

import android.content.Context
import androidx.collection.LruCache
import kotlinx.coroutines.*
import kotlinx.serialization.json.Json
import kotlinx.serialization.builtins.serializer
import app.hitomi.engine.*
import app.hitomi.engine.hitomi.*
import app.hitomi.engine.util.DefaultQuery
import app.hitomi.engine.util.downloader.Cache
import java.io.File
import kotlin.coroutines.EmptyCoroutineContext
import java.util.concurrent.atomic.AtomicLong

object HitomiData {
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
        originalOkHttpClient().newBuilder()
            .connectTimeout(30, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(30, java.util.concurrent.TimeUnit.SECONDS)
            .writeTimeout(30, java.util.concurrent.TimeUnit.SECONDS)
            .addInterceptor { chain ->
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
    private val prefetchScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var prefetchJob: Job? = null

    @JvmStatic fun queryLabel(serialized: String?): String = serialized?.let {
        runCatching { Json.decodeFromString<SearchQuery>(it).toQueryText() ?: "组合搜索" }.getOrDefault("")
    }.orEmpty()

    private fun buildCacheKey(serialized: String?, text: String?, sort: SortMode): String {
        val parsedSerialized = serialized?.let { runCatching { Json.decodeFromString<SearchQuery>(it) }.getOrNull() }
        val query = DefaultQuery.apply(parsedSerialized ?: text?.let(::parseQueryText))
        val readLaterKey = if (query?.usesReadLater() == true) app.hitomi.engine.readLater.items else ""
        val favoriteTagsKey = if (query?.usesFavoriteArtists() == true) favoriteTags.items else ""
        return "${query?.let { Json.encodeToString(SearchQuery.serializer(), it) }}|$sort|$readLaterKey|$favoriteTagsKey"
    }

    internal const val POPULAR_MAX_ITEMS = 50
    internal const val POPULAR_MAX_PAGES = 2

    internal fun capPopularIds(ids: IntArray, pageSize: Int): IntArray {
        val cap = minOf(POPULAR_MAX_ITEMS, pageSize.coerceAtLeast(1) * POPULAR_MAX_PAGES)
        return if (ids.size > cap) ids.copyOf(cap) else ids
    }

    internal fun peekCachedPage(
        serialized: String?, text: String?, popular: Boolean, page: Int, pageSize: Int,
    ): GalleryIdPage? {
        val sort = if (popular) SortMode.POPULAR_TODAY else searchState.state.sortMode
        val key = buildCacheKey(serialized, text, sort.indexMode)
        val cached = indexCache.get(key)?.takeIf {
            it.generation == generation.get() && System.nanoTime() - it.fetchedAt < 120_000_000_000L
        } ?: return null
        val scoped = if (popular) capPopularIds(cached.ids, pageSize) else cached.ids
        return scoped.galleryPage(page, pageSize, sort.isAscending)
    }

    internal fun prefetchGalleryInfos(context: Context, ids: IntArray, limit: Int = perPage()) {
        val appContext = context.applicationContext
        val subset = if (ids.size <= limit) ids else ids.copyOf(limit)
        if (subset.isEmpty()) return
        prefetchJob?.cancel()
        prefetchJob = prefetchScope.launch {
            val ggDeferred = async {
                try {
                    hitomiClient.gg.snapshot()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
            }
            val diskCache = runCatching {
                app.hitomi.EhApplication.getConaco(appContext).beerBelly.diskCache
            }.getOrNull()
            val slots = kotlinx.coroutines.sync.Semaphore(8)
            subset.mapIndexed { index, id ->
                launch {
                    slots.acquire()
                    try {
                        val info = withTimeoutOrNull(15_000) { Cache.getInstance(appContext, id).getGalleryInfo() }
                        if (index < 6 && info != null && diskCache != null) {
                            val cover = info.files.firstOrNull()
                            val snap = ggDeferred.await()
                            if (cover != null && snap != null) {
                                val key = app.hitomi.client.EhCacheKeyFactory.getThumbKey(id.toLong())
                                if (!diskCache.contain(key)) {
                                    val url = thumbnailUrlWithSnapshot(snap, cover, false)
                                    val req = okhttp3.Request.Builder().url(url).build()
                                    nativeHttp.newCall(req).execute().use { resp ->
                                        val body = resp.body
                                        if (resp.isSuccessful && body != null) {
                                            app.hitomi.EhApplication.getConaco(appContext)
                                                .beerBelly.putRawToDisk(key, body.byteStream())
                                        }
                                    }
                                }
                            }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        // Best-effort prefetch
                    } finally {
                        slots.release()
                    }
                }
            }.forEach { it.join() }
            ggDeferred.cancel()
        }
    }

    suspend fun searchPage(
        serialized: String?, text: String?, popular: Boolean, page: Int, pageSize: Int, refresh: Boolean,
    ): GalleryIdPage {
        val sort = if (popular) SortMode.POPULAR_TODAY else searchState.state.sortMode
        val result = ids(serialized, text, sort.indexMode, refresh)
        val scoped = if (popular) capPopularIds(result, pageSize) else result
        return scoped.galleryPage(page, pageSize, sort.isAscending)
    }

    private fun SearchQuery.usesFavoriteArtists(): Boolean = when (this) {
        is SearchQuery.FavoriteArtists -> true
        is SearchQuery.And -> queries.any { it.usesFavoriteArtists() }
        is SearchQuery.Or -> queries.any { it.usesFavoriteArtists() }
        is SearchQuery.Not -> query.usesFavoriteArtists()
        else -> false
    }

    private suspend fun ids(serialized: String?, text: String?, sort: SortMode, refresh: Boolean): IntArray {
        val parsedSerialized = serialized?.let { runCatching { Json.decodeFromString<SearchQuery>(it) }.getOrNull() }
        val query = DefaultQuery.apply(parsedSerialized ?: text?.let(::parseQueryText))
        val readLaterKey = if (query?.usesReadLater() == true) app.hitomi.engine.readLater.items else ""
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
    @JvmStatic fun invalidate() {
        generation.incrementAndGet()
        prefetchJob?.cancel()
    }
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
    @JvmStatic fun translationLanguages() = app.hitomi.engine.util.getAvailableLanguages().toTypedArray()
    @JvmStatic fun setTranslationLanguage(value: String) {
        settings.update { it.copy(tagTranslation = value) }
        app.hitomi.engine.util.updateTranslations()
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
    private fun storedTag(value: String) = queryTag(value).let { app.hitomi.engine.types.Tag.parseNamespaced("${it.namespace}:${it.tag}") }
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
        if (defaults != null) app.hitomi.engine.util.Preferences["default_query"] = defaults
        invalidate()
    }
    @JvmStatic fun translate(value: String): String {
        val ns = value.substringBefore(':', "language")
        val tag = value.substringAfter(':')
        if (ns == "language" && tag in setOf("japanese", "chinese", "english")) {
            return languageLabel(tag)
        }
        return app.hitomi.engine.util.translations[tag] ?: tag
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

    internal suspend fun thumbnailSnapshot(): Gg.Snapshot = hitomiClient.gg.snapshot()

    internal fun thumbnailUrl(snapshot: Gg.Snapshot, image: GalleryFiles, small: Boolean): String =
        thumbnailUrlWithSnapshot(snapshot, image, small)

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
        val data = loadInfo(context, id)
        require(index in data.files.indices) { "页面索引越界: $index / ${data.files.size}" }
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
        val data = loadInfo(context, id)
        require(index in data.files.indices) { "页面索引越界: $index / ${data.files.size}" }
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
    @JvmStatic fun readLater(id: Int, add: Boolean) { if (add) app.hitomi.engine.readLater.add(id) else app.hitomi.engine.readLater.remove(id) }
    @JvmStatic fun isReadLater(id: Int) = app.hitomi.engine.readLater.items.contains(id)
    @JvmStatic fun exportSearchData(): String = Json.encodeToString(SearchBackup.serializer(), SearchBackup(
        perPage = perPage(), simplifiedSearch = simplifiedSearch(), tagTranslation = translationLanguage(), maxRequests = maxRequests(),
        defaults = Json.decodeFromString(DefaultQuery.signature), favoriteTags = favoriteTags.items,
        readLater = app.hitomi.engine.readLater.items, histories = histories.items, searchHistory = searchHistory.items,
        watches = watchlist.items, query = searchState.state.query, sort = searchState.state.sortMode,
    ))
    @JvmStatic fun validateSearchData(value: String) { SearchBackup.decode(value) }
    @JvmStatic fun importSearchData(value: String) {
        val data = SearchBackup.decode(value)
        settings.update { it.copy(perPage = data.perPage, simplifiedSearch = data.simplifiedSearch, tagTranslation = data.tagTranslation, maxConcurrentDownload = data.maxRequests) }
        app.hitomi.engine.util.Preferences["default_query"] = Json.encodeToString(kotlinx.serialization.builtins.ListSerializer(String.serializer()), data.defaults)
        favoriteTags.addAll(data.favoriteTags); app.hitomi.engine.readLater.addAll(data.readLater)
        histories.addAll(data.histories); searchHistory.addAll(data.searchHistory)
        for (watch in data.watches) if (!watchlist.contains(watch.query)) { watchlist.toggle(watch.query); watchlist.set(watch) }
        searchState.set(searchState.state.copy(query = data.query, sortMode = data.sort, page = 1))
        setMaxConcurrentRequests(data.maxRequests); app.hitomi.engine.util.updateTranslations(); invalidate()
    }
}
