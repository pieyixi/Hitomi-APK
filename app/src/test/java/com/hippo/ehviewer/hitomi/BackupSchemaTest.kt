package com.hippo.ehviewer.hitomi

import android.app.Application
import android.database.sqlite.SQLiteDatabase
import com.hippo.ehviewer.dao.DaoMaster
import org.greenrobot.greendao.database.StandardDatabase
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class BackupSchemaTest {
    private fun schema(): File {
        val file = File.createTempFile("hitomi-schema-", ".db", RuntimeEnvironment.getApplication().cacheDir)
        SQLiteDatabase.openOrCreateDatabase(file, null).use { database ->
            DaoMaster.createAllTables(StandardDatabase(database), false)
            database.version = DaoMaster.SCHEMA_VERSION
        }
        return file
    }
    @Test fun `real native schema with GROUP column passes backup validation`() {
        val file = schema()
        try { UserBackup.validateDatabase(file) } finally { file.delete() }
    }
    @Test fun `missing columns are rejected rather than treated as quoted string literals`() {
        val file = schema()
        try {
            SQLiteDatabase.openDatabase(file.path, null, 0).use {
                it.execSQL("DROP TABLE `Gallery_Tags`")
                it.execSQL("CREATE TABLE `Gallery_Tags` (`GID` INTEGER)")
            }
            assertThrows(android.database.sqlite.SQLiteException::class.java) { UserBackup.validateDatabase(file) }
        } finally { file.delete() }
    }
}
