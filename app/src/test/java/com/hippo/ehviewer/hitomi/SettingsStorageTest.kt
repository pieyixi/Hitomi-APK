package com.hippo.ehviewer.hitomi

import android.app.Application
import com.hippo.ehviewer.Settings
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class SettingsStorageTest {
    @Test fun `legacy light black and automatic preferences cannot change fixed dark theme`() {
        Settings.initialize(RuntimeEnvironment.getApplication())
        for (oldTheme in listOf("0", "1", "2")) {
            Settings.putString(Settings.KEY_THEME, oldTheme)
            Settings.putBoolean(Settings.KEY_THEME_AUTO_SWITCH, true)
            assertEquals(Settings.THEME_DARK, Settings.getTheme())
            assertFalse(Settings.isThemeAutoSwitchAvailable())
        }
        Settings.putTheme(Settings.THEME_LIGHT)
        assertEquals(Settings.THEME_DARK, Settings.getTheme())
    }
    @Test fun `backup refuses private keys and preference type changes`() {
        UserBackup.validatePreferences(JSONObject().put("reading_direction", "0").put("media_scan", false).put("screen_lightness", 50))
        for (value in listOf(JSONObject().put("image_path", "/old/shared/path"), JSONObject().put("security", "secret"), JSONObject().put("media_scan", "true"), JSONObject().put("screen_lightness", -1))) {
            assertThrows(IllegalArgumentException::class.java) { UserBackup.validatePreferences(value) }
        }
    }
    @Test fun `download root ignores stale locations and rejects other directories`() {
        val context = RuntimeEnvironment.getApplication()
        org.robolectric.shadows.ShadowEnvironment.setExternalStorageState(android.os.Environment.MEDIA_MOUNTED)
        com.hippo.ehviewer.AppConfig.initialize(context)
        Settings.initialize(context)
        val unrelated = File(context.cacheDir, "unrelated-owner").apply { mkdirs() }
        val sentinel = File(unrelated, "keep.txt").apply { writeText("untouched") }
        Settings.putString(Settings.KEY_DOWNLOAD_SAVE_SCHEME, "file")
        Settings.putString(Settings.KEY_DOWNLOAD_SAVE_PATH, unrelated.path)
        val download = Settings.getDownloadLocation()!!
        val expected = File(File(android.os.Environment.getExternalStorageDirectory(), "Hitomi"), "download")
        assertEquals(android.net.Uri.fromFile(expected), download.uri)
        assertThrows(IllegalArgumentException::class.java) { Settings.putDownloadLocation(com.hippo.unifile.UniFile.fromFile(unrelated)!!) }
        assertEquals("untouched", sentinel.readText())
        assertTrue(com.hippo.ehviewer.client.EhConfig.UPDATE_PATH.startsWith("Hitomi/"))
        assertTrue(com.hippo.ehviewer.client.EhConfig.ARCHIVER_PATH.startsWith("Hitomi/"))
        assertTrue(com.hippo.ehviewer.client.EhConfig.TORRENT_PATH.startsWith("Hitomi/"))
    }
}
