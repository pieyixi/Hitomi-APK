package com.hippo.ehviewer.ui.fragment;

import android.content.SharedPreferences;
import android.os.Bundle;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.preference.Preference;
import androidx.preference.PreferenceFragmentCompat;
import androidx.preference.PreferenceScreen;
import androidx.recyclerview.widget.RecyclerView;

import com.hippo.ehviewer.R;

public class SettingsHeaders extends PreferenceFragmentCompat{
    public SettingsHeaders() {
        super();
    }

    @Override
    public void onCreatePreferences(@Nullable Bundle savedInstanceState, @Nullable String rootKey) {
        setPreferencesFromResource(R.xml.settings_headers, rootKey);
    }

    @Override
    public void onDisplayPreferenceDialog(@NonNull Preference preference) {
        super.onDisplayPreferenceDialog(preference);
    }

    @Override
    public void onNavigateToScreen(@NonNull PreferenceScreen preferenceScreen) {
        super.onNavigateToScreen(preferenceScreen);
    }

    @Override
    public boolean onPreferenceTreeClick(@NonNull Preference preference) {
        if (getParentFragment() instanceof com.hippo.ehviewer.ui.scene.SettingsScene scene && preference.getFragment() != null) {
            return scene.onPreferenceStartFragment(this, preference);
        }
        com.hippo.ehviewer.ui.scene.SettingsScene.updatePreferenceTitle(this, preference.getTitle());
        preference.setOnPreferenceChangeListener(this::onPreferenceChange);
        return super.onPreferenceTreeClick(preference);
    }

    private boolean onPreferenceChange(Preference preference, Object o) {
        return false;
    }

}
