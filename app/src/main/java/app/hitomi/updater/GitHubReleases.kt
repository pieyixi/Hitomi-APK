package app.hitomi.updater

import java.io.IOException
import java.io.File
import java.net.ProxySelector
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Authenticator
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONException
import org.json.JSONObject
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

object GitHubReleases {
    private const val REPOSITORY = "pieyixi/Hitomi-APK"
    data class Release(val name: String, val url: String, val size: Long, val digest: String)
    private val versionPattern = Regex("v?([0-9]+)\\.([0-9]+)\\.([0-9]+)")
    private fun buildClient(
        timeoutSeconds: Long,
        proxySelector: ProxySelector?,
        proxyAuthenticator: Authenticator? = null,
    ): OkHttpClient =
        OkHttpClient.Builder().apply {
            callTimeout(timeoutSeconds, TimeUnit.SECONDS)
            if (proxySelector != null) proxySelector(proxySelector)
            if (proxyAuthenticator != null) proxyAuthenticator(proxyAuthenticator)
        }.build()

    private suspend fun Call.await(): Response = suspendCancellableCoroutine { cont ->
        cont.invokeOnCancellation { cancel() }
        enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (cont.isActive) cont.resumeWithException(e)
            }
            override fun onResponse(call: Call, response: Response) {
                if (cont.isActive) {
                    cont.resume(response)
                } else {
                    response.close()
                }
            }
        })
    }

    suspend fun check(
        installedVersion: String,
        proxySelector: ProxySelector? = null,
        proxyAuthenticator: Authenticator? = null,
    ): Release? = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url("https://api.github.com/repos/$REPOSITORY/releases/latest")
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "Hitomi-Update-Check")
            .build()
        buildClient(12, proxySelector, proxyAuthenticator).newCall(request).await().use { response ->
            if (!response.isSuccessful) throw IOException("Release check returned HTTP ${response.code}")
            try {
                val release = JSONObject(response.body.string())
                val tag = release.getString("tag_name")
                if (!isNewer(tag, installedVersion)) return@withContext null
                val name = "Hitomi-${tag.removePrefix("v")}.apk"
                val url = "https://github.com/$REPOSITORY/releases/download/$tag/$name"
                val assets = release.getJSONArray("assets")
                for (index in 0 until assets.length()) {
                    val asset = assets.getJSONObject(index)
                    if (asset.optString("name") != name || asset.optString("browser_download_url") != url) continue
                    val size = asset.optLong("size")
                    val digest = asset.optString("digest")
                    if (size in 1..150_000_000 && digest.matches(Regex("sha256:[a-f0-9]{64}"))) {
                        return@withContext Release(name, url, size, digest.substringAfter(':'))
                    }
                }
                throw IOException("No verifiable APK in the latest release")
            } catch (error: JSONException) {
                throw IOException("Invalid release response", error)
            }
        }
    }

    suspend fun download(
        release: Release,
        cache: File,
        proxySelector: ProxySelector? = null,
        proxyAuthenticator: Authenticator? = null,
    ): File = withContext(Dispatchers.IO) {
        val file = File.createTempFile("hitomi-update-", ".apk", cache)
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            buildClient(300, proxySelector, proxyAuthenticator).newCall(Request.Builder().url(release.url).build()).await().use { response ->
                if (!response.isSuccessful) throw IOException("Download returned HTTP ${response.code}")
                var size = 0L
                file.outputStream().use { output ->
                    response.body.byteStream().use { input ->
                        val buffer = ByteArray(32 * 1024)
                        while (true) {
                            ensureActive()
                            val count = input.read(buffer)
                            if (count < 0) break
                            size += count
                            if (size > release.size) throw IOException("APK exceeds expected size")
                            digest.update(buffer, 0, count)
                            output.write(buffer, 0, count)
                        }
                    }
                }
                if (size != release.size || digest.digest().joinToString("") { "%02x".format(it) } != release.digest) {
                    throw IOException("APK verification failed")
                }
            }
            file
        } catch (error: Exception) {
            file.delete()
            throw error
        }
    }

    internal fun isNewer(releaseTag: String, installedVersion: String): Boolean {
        val release = parseVersion(releaseTag)
        val installed = parseVersion(installedVersion)
        for (index in release.indices) {
            val comparison = release[index].compareTo(installed[index])
            if (comparison != 0) return comparison > 0
        }
        return false
    }

    private fun parseVersion(version: String): List<Int> {
        val match = versionPattern.matchEntire(version) ?: throw IOException("Unsupported version format")
        return match.groupValues.drop(1).map { it.toIntOrNull() ?: throw IOException("Version component is too large") }
    }
}
