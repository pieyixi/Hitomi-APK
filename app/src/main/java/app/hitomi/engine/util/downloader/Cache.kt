/*
 *     Pupil, Hitomi.la viewer for Android
 *     Copyright (C) 2020  tom5079
 *
 *     This program is free software: you can redistribute it and/or modify
 *     it under the terms of the GNU General Public License as published by
 *     the Free Software Foundation, either version 3 of the License, or
 *     (at your option) any later version.
 *
 *     This program is distributed in the hope that it will be useful,
 *     but WITHOUT ANY WARRANTY; without even the implied warranty of
 *     MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *     GNU General Public License for more details.
 *
 *     You should have received a copy of the GNU General Public License
 *     along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */

package app.hitomi.engine.util.downloader

import android.content.Context
import android.content.ContextWrapper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import app.hitomi.engine.hitomi.GalleryBlock
import app.hitomi.engine.hitomi.GalleryFiles
import app.hitomi.engine.hitomi.GalleryInfo
import app.hitomi.engine.hitomi.getGalleryInfo
import app.hitomi.engine.hitomi.hitomiClient
import app.hitomi.engine.hitomi.json
import java.io.File
import java.util.concurrent.ConcurrentHashMap

@Serializable
data class OldReader(
    val code: String,
    val galleryInfo: OldGalleryInfo,
)

@Serializable
data class OldGalleryInfo(
    val language_localname: String? = null,
    val language: String? = null,
    val date: String? = null,
    val files: List<OldGalleryFiles>,
    val id: Int? = null,
    val type: String? = null,
    val title: String? = null,
)

@Serializable
data class OldGalleryFiles(
    val width: Int,
    val hash: String,
    val haswebp: Int = 0,
    val name: String,
    val height: Int,
    val hasavif: Int = 0,
    val hasavifsmalltn: Int? = 0,
)

@Serializable
data class OldMetadata(
    var galleryBlock: GalleryBlock? = null,
    var reader: OldReader? = null,
    var imageList: MutableList<String?>? = null,
)

@Serializable
data class Metadata(
    var galleryBlock: GalleryBlock? = null,
    var galleryInfo: GalleryInfo? = null,
    var imageList: MutableList<String?>? = null,
) {
    constructor(old: OldMetadata) : this(
        old.galleryBlock,
        old.reader?.galleryInfo?.let { oldGalleryInfo ->
            GalleryInfo(
                oldGalleryInfo.id.toString(),
                oldGalleryInfo.title ?: "",
                null,
                oldGalleryInfo.language,
                oldGalleryInfo.type ?: "",
                oldGalleryInfo.date ?: "",
                files = oldGalleryInfo.files.map {
                    GalleryFiles(
                        it.width,
                        it.hash,
                        it.haswebp,
                        it.name,
                        it.height,
                        it.hasavif,
                        it.hasavifsmalltn,
                    )
                },
            )
        },
        old.imageList,
    )
}

class Cache private constructor(context: Context, val galleryID: Int) : ContextWrapper(context.applicationContext) {
    companion object {
        private const val MAX_INSTANCES = 512
        private val writeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private val instances = object : LinkedHashMap<Int, Cache>(64, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, Cache>?): Boolean {
                return size > MAX_INSTANCES
            }
        }

        @Synchronized
        fun getInstance(context: Context, galleryID: Int): Cache =
            instances[galleryID] ?: Cache(context.applicationContext, galleryID).also { instances[galleryID] = it }

        @Synchronized
        fun delete(context: Context, galleryID: Int) {
            instances.remove(galleryID)?.deleted = true
            File(context.applicationContext.cacheDir, "imageCache/$galleryID").deleteRecursively()
        }
    }

    private val cacheDirForGallery = File(cacheDir, "imageCache/$galleryID")

    private fun metadataFile(): File = File(cacheDirForGallery, ".metadata")

    private fun readMetadata(): Metadata = kotlin.runCatching {
        val file = metadataFile()
        if (!file.isFile) return@runCatching null
        val text = file.readText()
        kotlin.runCatching {
            Json.decodeFromString<Metadata>(text)
        }.getOrElse {
            Metadata(json.decodeFromString<OldMetadata>(text))
        }
    }.getOrNull() ?: Metadata()

    @Volatile
    private var loadedMetadata: Metadata? = null

    @Volatile
    private var deleted = false

    private val writeMutex = Mutex()

    private fun writeMetadata(data: Metadata) {
        if (deleted) return
        val file = metadataFile()
        kotlin.runCatching {
            if (!cacheDirForGallery.isDirectory) cacheDirForGallery.mkdirs()
            val encoded = Json.encodeToString(data)
            val tmp = File(cacheDirForGallery, ".metadata.tmp")
            tmp.writeText(encoded)
            if (deleted) {
                tmp.delete()
                return@runCatching
            }
            if (!tmp.renameTo(file)) {
                file.writeText(encoded)
                tmp.delete()
            }
        }
    }

    private val infoMutex = Mutex()

    suspend fun getGalleryInfo(): GalleryInfo = infoMutex.withLock {
        val existing = loadedMetadata?.galleryInfo
        if (existing != null) return@withLock existing

        withContext(Dispatchers.IO) {
            val meta = loadedMetadata ?: readMetadata().also { loadedMetadata = it }
            meta.galleryInfo ?: hitomiClient.getGalleryInfo(galleryID).also {
                meta.galleryInfo = it
                if (meta.imageList == null) {
                    meta.imageList = MutableList(it.files.size) { null }
                }
                val snapshot = meta.copy(imageList = meta.imageList?.toMutableList())
                writeScope.launch {
                    writeMutex.withLock { writeMetadata(snapshot) }
                }
            }
        }
    }
}
