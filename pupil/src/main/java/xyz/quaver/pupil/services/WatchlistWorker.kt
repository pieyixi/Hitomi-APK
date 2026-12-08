/*
 *     Pupil, Hitomi.la viewer for Android
 *     Copyright (C) 2019  tom5079
 *
 *     This program is free software: you can redistribute it and/or modify
 *     it under the terms of the GNU General Public License as published by
 *     the Free Software Foundation, either version 3 of the License, or
 *     (at your option) any later version.
 *
 *     This program is distributed in the hope that it will be useful,
 *     but WITHOUT ANY WARRANTY; without even the implied warranty of
 *     MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *     GNU General Public License for more details.
 *
 *     You should have received a copy of the GNU General Public License
 *     along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */

package xyz.quaver.pupil.services

import android.content.Context
import android.content.Intent
import androidx.work.CoroutineWorker
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.serialization.json.Json
import xyz.quaver.pupil.hitomi.SearchQuery
import xyz.quaver.pupil.ui.MainComposeActivity

/** 只为升级时取消旧任务保留类名，不能再创建订阅或联网检查。 */
class WatchlistWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result = Result.success()
    companion object {
        fun sync(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork("watchlist")
            WorkManager.getInstance(context).cancelUniqueWork("watchlist-check-now")
            val manager = androidx.core.app.NotificationManagerCompat.from(context)
            xyz.quaver.pupil.watchlist.items.forEach { manager.cancel("watchlist", it.query.hashCode()) }
        }
    }
}
private const val EXTRA_QUERY = "watchlist_query"

/**
 * Opens the app on the watched query, closing whatever it had opened over the
 * list. SINGLE_TOP so the app it is already showing takes the query through
 * [android.app.Activity.onNewIntent] rather than being torn down and rebuilt
 * around it.
 */
fun watchlistIntent(context: Context, query: SearchQuery): Intent =
    (xyz.quaver.pupil.bridge.PupilData.nativeMainActivity?.let { Intent().setClassName(context, it) }
        ?: Intent(context, MainComposeActivity::class.java))
        .setFlags(
            Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP,
        )
        .putExtra(EXTRA_QUERY, Json.encodeToString(SearchQuery.serializer(), query))

/** The query [watchlistIntent] was built for, if this is one of those intents. */
fun Intent.watchlistQuery(): SearchQuery? = getStringExtra(EXTRA_QUERY)?.let {
    runCatching { Json.decodeFromString(SearchQuery.serializer(), it) }.getOrNull()
}
