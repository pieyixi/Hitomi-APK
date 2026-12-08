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
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.lifecycleScope
import androidx.preference.Preference
import com.hippo.ehviewer.BuildConfig
import com.hippo.ehviewer.R
import com.hippo.ehviewer.ui.LicenseActivity
import com.hippo.ehviewer.updater.GitHubReleases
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
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val newerTag = GitHubReleases.check(BuildConfig.VERSION_NAME)
                if (!isResumed) return@launch
                if (newerTag == null) {
                    Toast.makeText(requireContext(), R.string.release_check_up_to_date, Toast.LENGTH_SHORT).show()
                } else {
                    AlertDialog.Builder(requireContext())
                        .setMessage(getString(R.string.release_check_available, newerTag.removePrefix("v")))
                        .setPositiveButton(R.string.release_check_open) { _, _ ->
                            openReleasePage("${GitHubReleases.PAGE}/tag/$newerTag")
                        }
                        .setNegativeButton(android.R.string.cancel, null)
                        .show()
                }
            } catch (_: IOException) {
                if (isResumed) {
                    AlertDialog.Builder(requireContext())
                        .setMessage(R.string.release_check_unavailable)
                        .setPositiveButton(R.string.release_check_open) { _, _ -> openReleasePage(GitHubReleases.PAGE) }
                        .setNegativeButton(android.R.string.cancel, null)
                        .show()
                }
            } finally {
                preference.isEnabled = true
            }
        }
    }

    private fun openReleasePage(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(requireContext(), R.string.release_check_no_browser, Toast.LENGTH_SHORT).show()
        }
    }
}
