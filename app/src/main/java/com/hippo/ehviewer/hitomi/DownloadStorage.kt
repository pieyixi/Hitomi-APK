package com.hippo.ehviewer.hitomi

import android.content.Context
import com.hippo.ehviewer.Settings

/** 只设置 Hitomi 自己的下载目录。绝不读取或枚举其他应用的旧目录。 */
object DownloadStorage {
    private fun prefs(context: Context) = context.getSharedPreferences("hitomi_storage_migration", Context.MODE_PRIVATE)
    @JvmStatic fun migrate(context: Context) {
        val saved = prefs(context)
        if (saved.getBoolean("isolated_v1", false)) return
        val directory = Settings.getDownloadLocation() ?: return
        Settings.putDownloadLocation(directory)
        saved.edit().putBoolean("isolated_v1", true).commit()
    }
}
