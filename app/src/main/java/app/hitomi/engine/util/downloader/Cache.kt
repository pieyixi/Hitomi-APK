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
import kotlinx.coroutines.Dispatchers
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

class Cache private constructor(context: Context, val galleryID: Int) : ContextWrapper(context) {
    companion object {
        val instances = ConcurrentHashMap<Int, Cache>()

        fun getInstance(context: Context, galleryID: Int) =
            instances[galleryID] ?: synchronized(this) {
                instances[galleryID] ?: Cache(context, galleryID).also { instances[galleryID] = it }
            }

        @Synchronized
        fun delete(context: Context, galleryID: Int) {
            File(context.cacheDir, "imageCache/$galleryID").deleteRecursively()
            instances.remove(galleryID)
        }
    }

    private val cacheDirForGallery = File(cacheDir, "imageCache/$galleryID")

    init {
        cacheDirForGallery.mkdirs()
    }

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

    var metadata = readMetadata()

    private fun writeMetadata() {
        val file = metadataFile()
        kotlin.runCatching {
            if (!cacheDirForGallery.isDirectory) cacheDirForGallery.mkdirs()
            file.writeText(Json.encodeToString(metadata))
        }
    }

    private val infoMutex = Mutex()

    suspend fun getGalleryInfo(): GalleryInfo = infoMutex.withLock {
        metadata.galleryInfo
            ?: withContext(Dispatchers.IO) {
                hitomiClient.getGalleryInfo(galleryID).also {
                    metadata.galleryInfo = it
                    if (metadata.imageList == null) {
                        metadata.imageList = MutableList(it.files.size) { null }
                    }
                    writeMetadata()
                }
            }
    }
}
