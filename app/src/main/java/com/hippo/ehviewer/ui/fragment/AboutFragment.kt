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

package com.hippo.ehviewer.ui.fragment

import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.core.content.pm.PackageInfoCompat
import androidx.lifecycle.lifecycleScope
import androidx.preference.Preference
import com.hippo.content.FileProvider
import com.hippo.ehviewer.BuildConfig
import com.hippo.ehviewer.EhApplication
import com.hippo.ehviewer.R
import com.hippo.ehviewer.ui.LicenseActivity
import com.hippo.ehviewer.updater.GitHubReleases
import java.io.File
import java.io.IOException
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

    private fun checkForUpdates(preference: Preference) {
        preference.isEnabled = false
        val originalSummary = preference.summary
        val context = requireContext()
        viewLifecycleOwner.lifecycleScope.launch {
            var apk: File? = null
            val proxySelector = EhApplication.getEhProxySelector(context)
            try {
                val release = GitHubReleases.check(BuildConfig.VERSION_NAME, proxySelector)
                if (release == null) {
                    Toast.makeText(context, R.string.release_check_up_to_date, Toast.LENGTH_SHORT).show()
                    return@launch
                }
                preference.setSummary(R.string.release_check_downloading)
                val directory = File(context.cacheDir, "updates")
                if (!directory.isDirectory && !directory.mkdirs()) throw IOException("Cannot create update cache")
                val downloaded = GitHubReleases.download(release, directory, proxySelector)
                apk = downloaded
                if (!isResumed) {
                    downloaded.delete()
                    return@launch
                }
                val info = context.packageManager.getPackageArchiveInfo(downloaded.path, 0)
                if (info == null || info.packageName != context.packageName ||
                    PackageInfoCompat.getLongVersionCode(info) <= BuildConfig.VERSION_CODE.toLong()) {
                    downloaded.delete()
                    throw IOException("APK is not an update for this app")
                }
                val uri = FileProvider.getUriForFile(context, BuildConfig.FILE_PROVIDER_AUTHORITY, downloaded)
                startActivity(Intent(Intent.ACTION_VIEW)
                    .setDataAndType(uri, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
            } catch (_: IOException) {
                apk?.delete()
                Toast.makeText(context, R.string.release_update_failed, Toast.LENGTH_LONG).show()
            } catch (_: ActivityNotFoundException) {
                apk?.delete()
                Toast.makeText(context, R.string.release_update_failed, Toast.LENGTH_LONG).show()
            } finally {
                preference.summary = originalSummary
                preference.isEnabled = true
            }
        }
    }
}
