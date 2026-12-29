package app.hitomi.integration

import android.app.Activity
import android.app.ProgressDialog
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.lifecycleScope
import androidx.preference.ListPreference
import androidx.preference.Preference
import androidx.preference.PreferenceFragmentCompat
import kotlinx.coroutines.launch
import app.hitomi.engine.bridge.HitomiData

object SettingsExtras {
    @JvmStatic fun advanced(fragment: PreferenceFragmentCompat) {
        val context = fragment.requireContext()
        val requests = ListPreference(context).apply {
            isIconSpaceReserved = false
            key = "hitomi_max_requests"; isPersistent = false; title = "搜索请求并发数"
            entries = arrayOf("自动（64）", "4", "8", "16", "32", "64", "128")
            entryValues = arrayOf("0", "4", "8", "16", "32", "64", "128")
            value = HitomiData.maxRequests().toString()
            summaryProvider = ListPreference.SimpleSummaryProvider.getInstance()
            setOnPreferenceChangeListener { _, value -> HitomiData.setMaxRequests(value.toString().toInt()); true }
        }
        fragment.preferenceScreen.addPreference(requests)
        fun runBackup(success: String, operation: suspend () -> Unit) {
            fragment.lifecycleScope.launch {
                val dialog = ProgressDialog(context).apply { setMessage("正在处理本地备份…"); setCancelable(false); show() }
                val result = try { runCatching { operation() }.also { if (it.exceptionOrNull() is kotlinx.coroutines.CancellationException) throw it.exceptionOrNull()!! } }
                    finally {
                        val host = fragment.activity
                        if (dialog.isShowing && (host == null || (!host.isFinishing && !host.isDestroyed))) {
                            runCatching { dialog.dismiss() }
                        }
                    }
                if (fragment.isAdded) {
                    fragment.requireActivity().setResult(Activity.RESULT_OK)
                    result.fold({ Toast.makeText(context, success, Toast.LENGTH_LONG).show() }, { error ->
                        android.util.Log.e("HitomiBackup", "Local backup operation failed", error)
                        AlertDialog.Builder(context).setTitle("本地备份操作失败")
                            .setMessage(error.message ?: error.javaClass.simpleName)
                            .setPositiveButton(android.R.string.ok, null).show()
                    })
                }
            }
        }
        fun initialFolder() = android.provider.DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:Hitomi")
        val createContract = object : ActivityResultContracts.CreateDocument("application/json") {
            override fun createIntent(context: android.content.Context, input: String) = super.createIntent(context, input)
                .putExtra(android.provider.DocumentsContract.EXTRA_INITIAL_URI, initialFolder())
        }
        val openContract = object : ActivityResultContracts.OpenDocument() {
            override fun createIntent(context: android.content.Context, input: Array<String>) = super.createIntent(context, input)
                .putExtra(android.provider.DocumentsContract.EXTRA_INITIAL_URI, initialFolder())
        }
        val create = fragment.registerForActivityResult(createContract) { uri ->
            if (uri != null) runBackup("备份已保存") { UserBackup.export(context.applicationContext, uri) }
        }
        val open = fragment.registerForActivityResult(openContract) { uri ->
            if (uri != null) AlertDialog.Builder(context).setTitle("合并本地备份？")
                .setMessage("合并收藏、阅读历史、书签、下载记录、稍后阅读、收藏标签和搜索历史，并恢复搜索及阅读设置。保留现有记录；不修改漫画文件、下载目录、应用锁和代理密码。")
                .setNegativeButton(android.R.string.cancel, null).setPositiveButton(android.R.string.ok) { _, _ ->
                    runBackup("恢复完成；外观设置将在重新打开应用后生效") { UserBackup.restore(context.applicationContext, uri) }
                }.show()
        }
        fragment.preferenceScreen.addPreference(Preference(context).apply {
            isIconSpaceReserved = false
            key = "hitomi_export"; title = "备份本地数据"; summary = "收藏、书签、历史、下载记录，以及 HitomiEngine 搜索数据和常用设置；不包含漫画文件"
            setOnPreferenceClickListener {
                val dateStr = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())
                create.launch("Hitomi-backup-$dateStr.json")
                true
            }
        })
        fragment.preferenceScreen.addPreference(Preference(context).apply {
            isIconSpaceReserved = false
            key = "hitomi_import"; title = "恢复本地备份"; summary = "合并记录，恢复搜索与阅读设置"
            setOnPreferenceClickListener { open.launch(arrayOf("application/json", "application/octet-stream")); true }
        })
    }
}
