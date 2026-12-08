package com.hippo.ehviewer.ui.fragment;

import android.os.Bundle;
import androidx.annotation.Nullable;
import androidx.preference.Preference;
import androidx.preference.PreferenceFragmentCompat;
import androidx.preference.PreferenceGroup;
import androidx.preference.PreferenceScreen;

import com.hippo.ehviewer.R;
import com.hippo.ehviewer.ui.SettingsActivity;

import java.util.ArrayList;
import java.util.List;

public class BasePreferenceFragmentCompat extends PreferenceFragmentCompat {
    @Override
    public void onCreatePreferences(@Nullable Bundle savedInstanceState, @Nullable String rootKey) {
    }

    private void setBaseStyle(Preference preference) {
        preference.setIconSpaceReserved(false);
        if (preference instanceof PreferenceGroup group) {
            for (int i = 0; i < group.getPreferenceCount(); i++) {
                setBaseStyle(group.getPreference(i));
            }
        }
    }

    @Override
    public void setPreferenceScreen(PreferenceScreen preferenceScreen) {
        if (preferenceScreen != null)
            setBaseStyle(preferenceScreen);
        super.setPreferenceScreen(preferenceScreen);
    }

    @Override
    public void onDestroyView() {
        // Scene 的标题由子页面栈统一更新，销毁旧页面时不再覆盖新标题。
        if (getActivity() instanceof SettingsActivity legacy) legacy.setSettingsTitle(R.string.settings);
        super.onDestroyView();

    }



}
