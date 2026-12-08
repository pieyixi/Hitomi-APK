package com.hippo.ehviewer.hitomi

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Base64
import androidx.preference.PreferenceManager
import com.hippo.ehviewer.EhDB
import com.hippo.ehviewer.dao.DaoMaster
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import xyz.quaver.pupil.bridge.PupilData
import java.io.File

/** 本地数据库与 Pupil 搜索数据共同备份。白名单排除锁密码、代理密码、下载路径与设备权限。 */
object UserBackup {
    private const val MAX_SIZE = 64 * 1024 * 1024
    internal val preferenceTypes = mapOf(
        "theme" to "string", "theme_auto_switch" to "boolean", "apply_nav_bar_theme_color" to "boolean",
        "launch_page" to "string", "list_mode" to "string", "show_read_progress" to "boolean",
        "detail_size" to "string", "thumb_size" to "string", "history_info_size" to "string",
        "show_jpn_title" to "boolean", "show_gallery_pages" to "boolean", "cellular_network_warning" to "boolean",
        "screen_rotation" to "string", "reading_direction" to "string", "page_scaling" to "string", "start_position" to "string",
        "start_transfer_time" to "string", "keep_screen_on" to "boolean", "gallery_show_clock" to "boolean",
        "gallery_show_progress" to "boolean", "gallery_show_battery" to "boolean", "gallery_show_page_interval" to "boolean",
        "volume_page" to "boolean", "reverse_volume_page" to "boolean", "reading_fullscreen" to "boolean",
        "custom_screen_lightness" to "boolean", "screen_lightness" to "int", "media_scan" to "boolean",
        "download_thread" to "string", "preload_image" to "string", "download_list_pagination" to "boolean",
        "download_timeout" to "string", "download_order_asc" to "boolean", "sync_download_while_reading" to "boolean",
        "read_cache_size" to "string", "app_language" to "string",
    )

    internal fun validatePreferences(values: JSONObject) {
        for (key in values.keys()) {
            val value = values.get(key)
            when (preferenceTypes[key]) {
                "string" -> require(value is String && value.length < 100)
                "boolean" -> require(value is Boolean)
                "int" -> require(value is Int && value in 0..255)
                else -> require(false) { "备份包含不允许的设置：$key" }
            }
        }
    }

    private fun validateEntries(context: Context, values: JSONObject) {
        val androidNs = "http://schemas.android.com/apk/res/android"
        val appNs = "http://schemas.android.com/apk/res-auto"
        for (xml in listOf(com.hippo.ehviewer.R.xml.eh_settings, com.hippo.ehviewer.R.xml.read_settings,
            com.hippo.ehviewer.R.xml.download_settings, com.hippo.ehviewer.R.xml.advanced_settings)) {
            context.resources.getXml(xml).use { parser ->
                while (parser.next() != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
                    if (parser.eventType != org.xmlpull.v1.XmlPullParser.START_TAG) continue
                    val key = parser.getAttributeValue(androidNs, "key") ?: continue
                    val entries = parser.getAttributeResourceValue(appNs, "entryValues", 0)
                    if (values.has(key) && entries != 0) require(values.getString(key) in context.resources.getStringArray(entries)) { "设置取值不兼容：$key" }
                }
            }
        }
    }

    internal fun validateDatabase(file: File) {
        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).use { database ->
            require(database.version == DaoMaster.SCHEMA_VERSION) { "数据库版本不兼容" }
            database.rawQuery("PRAGMA integrity_check", null).use { require(it.moveToFirst() && it.getString(0) == "ok") }
            val session = DaoMaster(database).newSession()
            for (dao in session.allDaos) {
                // GROUP 等列名是 SQL 关键字。反引号既引用标识符，也避免双引号缺列时退化成字符串。
                val table = "`${dao.tablename.replace("`", "``")}`"
                val columns = dao.allColumns.map { "`${it.replace("`", "``")}`" }.toTypedArray()
                database.query(table, columns, null, null, null, null, null, "0").close()
            }
        }
    }

    suspend fun export(context: Context, target: Uri) {
        val search = withContext(Dispatchers.Main) { PupilData.exportSearchData() }
        withContext(Dispatchers.IO) {
            val file = File.createTempFile("hitomi-export-", ".db", context.cacheDir)
            try {
                check(EhDB.exportDB(context, file)) { "数据库导出失败" }
                val preferences = JSONObject()
                PreferenceManager.getDefaultSharedPreferences(context).all.forEach { (key, value) ->
                    if (key in preferenceTypes) preferences.put(key, value)
                }
                validatePreferences(preferences)
                val body = JSONObject().put("format", "hitomi-local-backup").put("version", 1)
                    .put("search", JSONObject(search)).put("preferences", preferences)
                    .put("database", Base64.encodeToString(file.readBytes(), Base64.NO_WRAP)).toString().toByteArray()
                require(body.size <= MAX_SIZE) { "备份文件超过 64 MB" }
                checkNotNull(context.contentResolver.openOutputStream(target, "wt")).use { it.write(body) }
            } finally { file.delete() }
        }
    }

    suspend fun restore(context: Context, source: Uri) {
        withContext(Dispatchers.IO) {
            val bytes = checkNotNull(context.contentResolver.openInputStream(source)).use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(16384)
                while (true) {
                    val count = input.read(buffer); if (count < 0) break
                    require(out.size() + count <= MAX_SIZE) { "备份文件超过 64 MB" }; out.write(buffer, 0, count)
                }
                out.toByteArray()
            }
            val body = JSONObject(bytes.toString(Charsets.UTF_8))
            require(body.getString("format") == "hitomi-local-backup" && body.getInt("version") == 1) { "不是支持的 Hitomi 备份" }
            val search = body.getJSONObject("search").toString()
            PupilData.validateSearchData(search)
            val preferences = body.getJSONObject("preferences"); validatePreferences(preferences)
            validateEntries(context, preferences)
            val db = Base64.decode(body.getString("database"), Base64.DEFAULT)
            require(db.size >= 16 && db.copyOfRange(0, 16).contentEquals("SQLite format 3\u0000".toByteArray())) { "备份数据库损坏" }
            val file = File.createTempFile("hitomi-import-", ".db", context.cacheDir)
            try {
                file.writeBytes(db)
                // 导入任何记录前检查完整性和全部 DAO 的列，防止损坏文件导入到一半。
                validateDatabase(file)
                val error = EhDB.importDB(context, file, Handler(Looper.getMainLooper()))
                check(error == null) { error ?: "数据库导入失败" }
                withContext(Dispatchers.Main) {
                    PupilData.importSearchData(search)
                    for (favorite in EhDB.getAllLocalFavorites()) PupilData.favorite(favorite.gid.toInt(), true)
                    val editor = PreferenceManager.getDefaultSharedPreferences(context).edit()
                    for (key in preferences.keys()) when (preferenceTypes[key]) {
                        "string" -> editor.putString(key, preferences.getString(key))
                        "boolean" -> editor.putBoolean(key, preferences.getBoolean(key))
                        "int" -> editor.putInt(key, preferences.getInt(key))
                    }
                    editor.apply()
                }
            } finally { file.delete() }
        }
    }
}
