/*
 * Copyright 2016 Hippo Seven
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package app.hitomi.ui.fragment

import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import androidx.lifecycle.lifecycleScope
import androidx.preference.Preference
import app.hitomi.BuildConfig
import app.hitomi.EhApplication
import app.hitomi.R
import app.hitomi.engine.createProxyAuthenticator
import app.hitomi.ui.LicenseActivity
import app.hitomi.updater.GitHubReleases
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlinx.coroutines.launch

class AboutFragment : BasePreferenceFragmentCompat() {
    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        setPreferencesFromResource(R.xml.about_settings, null)
        findPreference<Preference>("author")?.apply {
            summary = getString(R.string.settings_about_author_summary).replace('$', '@')
            setOnPreferenceClickListener {
                startActivity(Intent(requireContext(), LicenseActivity::class.java))
                true
            }
        }
        findPreference<Preference>("version")?.setOnPreferenceClickListener { preference ->
            checkForUpdates(preference)
            true
        }
    }

    @Suppress("DEPRECATION")
    private fun signingDigests(info: PackageInfo?): Set<String> {
        if (info == null) return emptySet()
        val sigs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val signingInfo = info.signingInfo ?: return emptySet()
            if (signingInfo.hasMultipleSigners()) signingInfo.apkContentsSigners else signingInfo.signingCertificateHistory
        } else {
            info.signatures
        } ?: return emptySet()
        val md = MessageDigest.getInstance("SHA-256")
        return sigs.map { sig ->
            md.reset()
            md.digest(sig.toByteArray()).joinToString("") { "%02x".format(it) }
        }.toSet()
    }

    @Suppress("DEPRECATION")
    private fun verifyMatchingSignature(context: android.content.Context, apkPath: String): Boolean {
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            PackageManager.GET_SIGNATURES
        }
        val installed = runCatching { context.packageManager.getPackageInfo(context.packageName, flags) }.getOrNull()
        val archive = context.packageManager.getPackageArchiveInfo(apkPath, flags)
        val installedDigests = signingDigests(installed)
        val archiveDigests = signingDigests(archive)
        return installedDigests.isNotEmpty() && installedDigests == archiveDigests
    }

    private fun checkForUpdates(preference: Preference) {
        preference.isEnabled = false
        val originalSummary = preference.summary
        val context = requireContext()
        viewLifecycleOwner.lifecycleScope.launch {
            var apk: File? = null
            val proxySelector = EhApplication.getEhProxySelector(context)
            val proxyAuthenticator = createProxyAuthenticator()
            try {
                val release = GitHubReleases.check(BuildConfig.VERSION_NAME, proxySelector, proxyAuthenticator)
                if (release == null) {
                    if (isAdded) Toast.makeText(context, R.string.release_check_up_to_date, Toast.LENGTH_SHORT).show()
                    return@launch
                }
                preference.setSummary(R.string.release_check_downloading)
                val directory = File(context.cacheDir, "updates")
                if (!directory.isDirectory && !directory.mkdirs()) throw IOException("Cannot create update cache")
                directory.listFiles()?.forEach { old ->
                    if (old.isFile && old.name.startsWith("hitomi-update-")) old.delete()
                }
                val downloaded = GitHubReleases.download(release, directory, proxySelector, proxyAuthenticator)
                apk = downloaded
                if (!isAdded) {
                    downloaded.delete()
                    return@launch
                }
                val info = context.packageManager.getPackageArchiveInfo(downloaded.path, 0)
                if (info == null || info.packageName != context.packageName ||
                    PackageInfoCompat.getLongVersionCode(info) <= BuildConfig.VERSION_CODE.toLong() ||
                    !verifyMatchingSignature(context, downloaded.path)) {
                    downloaded.delete()
                    throw IOException("APK is not a valid signed update for this app")
                }
                val uri = FileProvider.getUriForFile(context, BuildConfig.FILE_PROVIDER_AUTHORITY, downloaded)
                startActivity(Intent(Intent.ACTION_VIEW)
                    .setDataAndType(uri, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
            } catch (_: IOException) {
                apk?.delete()
                if (isAdded) Toast.makeText(context, R.string.release_update_failed, Toast.LENGTH_LONG).show()
            } catch (_: ActivityNotFoundException) {
                apk?.delete()
                if (isAdded) Toast.makeText(context, R.string.release_update_failed, Toast.LENGTH_LONG).show()
            } finally {
                preference.summary = originalSummary
                preference.isEnabled = true
            }
        }
    }
}
