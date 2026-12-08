package com.hippo.ehviewer.updater

import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONException
import org.json.JSONObject

object GitHubReleases {
    private const val REPOSITORY = "pieyixi/Hitomi-APK"
    const val PAGE = "https://github.com/$REPOSITORY/releases"
    private val versionPattern = Regex("v?([0-9]+)\\.([0-9]+)\\.([0-9]+)")
    private val client = OkHttpClient.Builder().callTimeout(12, TimeUnit.SECONDS).build()

    suspend fun check(installedVersion: String): String? = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url("https://api.github.com/repos/$REPOSITORY/releases/latest")
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "Hitomi-Update-Check")
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("Release check returned HTTP ${response.code}")
            val tag = try {
                JSONObject(response.body.string()).getString("tag_name")
            } catch (error: JSONException) {
                throw IOException("Invalid release response", error)
            }
            tag.takeIf { isNewer(it, installedVersion) }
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
