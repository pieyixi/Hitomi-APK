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

package app.hitomi.engine.services

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkManager
import androidx.work.WorkerParameters

/** 只为升级时取消旧任务保留类名，不能再创建订阅或联网检查。 */
class WatchlistWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result = Result.success()
    companion object {
        fun sync(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork("watchlist")
            WorkManager.getInstance(context).cancelUniqueWork("watchlist-check-now")
            val manager = androidx.core.app.NotificationManagerCompat.from(context)
            app.hitomi.engine.watchlist.items.forEach { manager.cancel("watchlist", it.query.hashCode()) }
        }
    }
}
