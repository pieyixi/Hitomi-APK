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

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

const val protocol = "https:"

@Serializable
data class Artist(
    val artist: String,
    val url: String,
)

@Serializable
data class Group(
    val group: String,
    val url: String,
)

@Serializable
data class Parody(
    val parody: String,
    val url: String,
)

@Serializable
data class Character(
    val character: String,
    val url: String,
)

@Serializable
data class Tag(
    val tag: String,
    val url: String,
    val female: String? = null,
    val male: String? = null,
)

@Serializable
data class Language(
    val galleryid: String,
    val url: String,
    val language_localname: String,
    val name: String,
)

@Serializable
data class GalleryInfo(
    val id: String,
    val title: String,
    val japanese_title: String? = null,
    val language: String? = null,
    val type: String,
    val date: String,
    val artists: List<Artist>? = null,
    val groups: List<Group>? = null,
    val parodys: List<Parody>? = null,
    val tags: List<Tag>? = null,
    val related: List<Int> = emptyList(),
    val languages: List<Language> = emptyList(),
    val characters: List<Character>? = null,
    val scene_indexes: List<Int>? = emptyList(),
    val files: List<GalleryFiles> = emptyList(),
)

val json = Json {
    isLenient = true
    ignoreUnknownKeys = true
    allowSpecialFloatingPointValues = true
    useArrayPolymorphism = true
}

@Suppress("EXPERIMENTAL_API_USAGE")
suspend fun HitomiClient.getGalleryInfo(galleryID: Int) =
    json.decodeFromString<GalleryInfo>(
        getText("$protocol//$domain/galleries/$galleryID.js")
            .trimStart()
            .removePrefix("var galleryinfo = ")
    )

//common.js
const val domain = "ltn.gold-usergeneratedcontent.net"
const val galleryblockextension = ".html"
const val galleryblockdir = "galleryblock"
const val nozomiextension = ".nozomi"

val evaluationContext = Dispatchers.Main + Job()

private val HASH_SUFFIX_REGEX = Regex("(..)(.)$")
private val SUBDOMAIN_HASH_REGEX = Regex("""/[0-9a-f]{61}([0-9a-f]{2})([0-9a-f])""")
private val URL_HOST_REGEX = Regex("""//..?\.(?:gold-usergeneratedcontent\.net|hitomi\.la)/""")
private val REAL_FULL_PATH_REGEX = Regex("""^.*(..)(.)$""")

internal class Gg(private val client: HitomiClient) {
    internal data class Snapshot(
        val defaultRoute: Int = 0,
        val map: Map<Int, Int> = emptyMap(),
        val b: String = "",
        val retrievedAt: Long = 0L,
    ) {
        fun m(g: Int): Int = map[g] ?: defaultRoute
    }

    private val mutex = Mutex()

    @Volatile
    private var snapshot = Snapshot()

    private suspend fun refresh(): Snapshot {
        val current = snapshot
        if (current.retrievedAt != 0L && (current.retrievedAt + 60000L) >= System.currentTimeMillis()) {
            return current
        }
        return withContext(Dispatchers.IO) {
            mutex.withLock {
                val locked = snapshot
                if (locked.retrievedAt != 0L && (locked.retrievedAt + 60000L) >= System.currentTimeMillis()) {
                    return@withLock locked
                }
                val ggjs = client.getText("$protocol//$domain/gg.js")

                val defaultMatch = Regex("var o = (\\d)").find(ggjs)
                    ?: throw java.io.IOException("Unexpected gg.js format: missing default route")
                val defaultRoute = defaultMatch.groupValues[1].toInt()
                val overrideMatch = Regex("o = (\\d); break;").find(ggjs)
                    ?: throw java.io.IOException("Unexpected gg.js format: missing override route")
                val o = overrideMatch.groupValues[1].toInt()

                val nextMap = HashMap<Int, Int>()
                Regex("case (\\d+):").findAll(ggjs).forEach {
                    val case = it.groupValues[1].toInt()
                    nextMap[case] = o
                }

                val bMatch = Regex("b: '(.+)'").find(ggjs)
                    ?: throw java.io.IOException("Unexpected gg.js format: missing path prefix")
                val nextB = bMatch.groupValues[1]

                Snapshot(defaultRoute, nextMap, nextB, System.currentTimeMillis()).also {
                    snapshot = it
                }
            }
        }
    }

    internal suspend fun snapshot(): Snapshot = refresh()

    suspend fun m(g: Int): Int = refresh().m(g)

    suspend fun b(): String = refresh().b

    fun s(h: String): String {
        val m = HASH_SUFFIX_REGEX.find(h)
            ?: throw IllegalArgumentException("Invalid image hash: $h")
        return m.groupValues.let { it[2] + it[1] }.toInt(16).toString(10)
    }
}

internal fun thumbnailUrlWithSnapshot(
    snapshot: Gg.Snapshot,
    image: GalleryFiles,
    small: Boolean,
): String {
    val dir = if (small) "webpsmalltn" else "webpbigtn"
    val path = REAL_FULL_PATH_REGEX.replace(image.hash, "$2/$1/${image.hash}")
    val url = "https://a.gold-usergeneratedcontent.net/$dir/$path.webp"
    val match = SUBDOMAIN_HASH_REGEX.find(url)
    val sub = if (match != null) {
        val g = (match.groupValues[2] + match.groupValues[1]).toIntOrNull(16)
        if (g != null) (97 + snapshot.m(g)).toChar().toString() + "tn" else ""
    } else {
        ""
    }
    return URL_HOST_REGEX.replace(url, "//$sub.gold-usergeneratedcontent.net/")
}

suspend fun HitomiClient.subdomainFromURL(
    url: String,
    base: String? = null,
    dir: String? = null,
): String {
    var retval = ""

    if (base.isNullOrBlank()) {
        when {
            dir == "webp" -> retval = "w"
            dir == "avif" -> retval = "a"
        }
    }

    val b = 16

    val m = SUBDOMAIN_HASH_REGEX.find(url) ?: return ""

    val g = m.groupValues.let { it[2] + it[1] }.toIntOrNull(b)

    if (g != null) {
        retval = if (base.isNullOrEmpty()) {
            retval + (1 + gg.m(g)).toString()
        } else {
            (97 + gg.m(g)).toChar().toString() + base
        }
    }

    return retval
}

suspend fun HitomiClient.urlFromUrl(url: String, base: String? = null, dir: String? = null): String {
    return URL_HOST_REGEX.replace(
        url,
        "//${subdomainFromURL(url, base, dir)}.gold-usergeneratedcontent.net/"
    )
}

suspend fun HitomiClient.fullPathFromHash(hash: String): String =
    "${gg.b()}${gg.s(hash)}/$hash"

fun realFullPathFromHash(hash: String): String =
    REAL_FULL_PATH_REGEX.replace(hash, "$2/$1/$hash")

suspend fun HitomiClient.urlFromHash(
    galleryID: Int,
    image: GalleryFiles,
    dir: String? = null,
    ext: String? = null,
): String {
    val ext = ext ?: dir ?: image.name.takeLastWhile { it != '.' }
    return buildString {
        append("https://a.gold-usergeneratedcontent.net/")
        if (dir != "webp" && dir != "avif") {
            append(dir)
            append("/")
        }
        append(fullPathFromHash(image.hash))
        append(".")
        append(ext)
    }
}

suspend fun HitomiClient.urlFromUrlFromHash(
    galleryID: Int,
    image: GalleryFiles,
    dir: String? = null,
    ext: String? = null,
    base: String? = null,
) =
    if (base == "tn")
        urlFromUrl(
            "https://a.gold-usergeneratedcontent.net/$dir/${realFullPathFromHash(image.hash)}.$ext",
            base,
        )
    else
        urlFromUrl(urlFromHash(galleryID, image, dir, ext), base, dir)

suspend fun HitomiClient.imageUrlFromImage(
    galleryID: Int,
    image: GalleryFiles,
    noWebp: Boolean,
): String {
    return urlFromUrlFromHash(galleryID, image, "webp")
//    return when {
//        noWebp ->
//            urlFromUrlFromHash(galleryID, image)
////        image.hasavif != 0 ->
////            urlFromUrlFromHash(galleryID, image, "avif", null, "a")
//        image.haswebp != 0 ->
//            urlFromUrlFromHash(galleryID, image, "webp", null, "a")
//        else ->
//            urlFromUrlFromHash(galleryID, image)
//    }
}
