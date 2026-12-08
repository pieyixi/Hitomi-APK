package com.hippo.ehviewer.ui.fragment;

import android.os.Bundle;
import android.text.TextUtils;

import androidx.annotation.Nullable;
import androidx.preference.Preference;

import com.hippo.ehviewer.Analytics;
import com.hippo.ehviewer.R;
import com.hippo.ehviewer.Settings;

/**
 * Created by Mo10 on 2018/2/10.
 */

public class PrivacyFragment extends BasePreferenceFragmentCompat
        implements Preference.OnPreferenceChangeListener {
    private static final String KEY_PATTERN_PROTECTION = "pattern_protection";

    @Override
    public void onCreatePreferences(@Nullable Bundle savedInstanceState, @Nullable String rootKey) {
        addPreferencesFromResource(R.xml.privacy_settings);
        Settings.putBoolean(Settings.KEY_ENABLE_ANALYTICS, false);
        for (String key : new String[]{"enable_analytics", "about_analytics"}) {
            Preference unsupported = findPreference(key); if (unsupported != null) unsupported.setVisible(false);
        }
        Preference enableAnalytics = findPreference(Settings.KEY_ENABLE_ANALYTICS);
        findPreference(KEY_PATTERN_PROTECTION).setTitle("启动图案保护");

        enableAnalytics.setOnPreferenceChangeListener(this);
        Preference secure = findPreference(Settings.KEY_SEC_SECURITY);
        if (secure != null) secure.setOnPreferenceChangeListener(this);
    }

    @Override
    public void onResume() {
        super.onResume();
        Preference patternProtection = findPreference(KEY_PATTERN_PROTECTION);
        patternProtection.setSummary(TextUtils.isEmpty(Settings.getSecurity()) ?
                R.string.settings_privacy_pattern_protection_not_set :
                R.string.settings_privacy_pattern_protection_set);
    }

    @Override
    public boolean onPreferenceChange(Preference preference, Object newValue) {
        String key = preference.getKey();
        if (Settings.KEY_SEC_SECURITY.equals(key) && newValue instanceof Boolean enabled) {
            Settings.putEnabledSecurity(enabled);
            if (enabled) requireActivity().getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
            else requireActivity().getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
            return true;
        }
        if (Settings.KEY_ENABLE_ANALYTICS.equals(key)) {
            if (newValue instanceof Boolean && (Boolean) newValue) {
                Analytics.start(getActivity());
            }
            return true;
        }
        return true;
    }
}
