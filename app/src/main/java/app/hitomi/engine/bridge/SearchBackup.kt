package app.hitomi.engine.bridge

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import app.hitomi.engine.hitomi.SearchQuery
import app.hitomi.engine.hitomi.SortMode
import app.hitomi.engine.types.Tag
import app.hitomi.engine.util.Watch

/** 只备份在原生宿主中使用的数据，不导入 Pupil 的闲置阅读器/下载器配置。 */
@Serializable
data class SearchBackup(
    val version: Int = 1,
    val perPage: Int,
    val simplifiedSearch: Boolean,
    val tagTranslation: String,
    val maxRequests: Int,
    val defaults: List<String>,
    val favoriteTags: List<Tag>,
    val readLater: List<Int>,
    val histories: List<Int>,
    val searchHistory: List<SearchQuery>,
    val watches: List<Watch>,
    val query: SearchQuery?,
    val sort: SortMode,
) {
    fun validate() = apply {
        require(version == 1 && perPage in 1..100 && maxRequests in 0..128) { "搜索备份版本或数值无效" }
        require(tagTranslation in listOf("", "en", "es", "id", "ko", "zh")) { "不支持的翻译语言" }
        require((readLater + histories).all { it > 0 }) { "作品编号无效" }
        require(watches.all { it.seen.all { id -> id > 0 } && it.newCount >= 0 && it.lastCheckedAt >= 0 })
        require(defaults.none { it.isBlank() })
    }
    companion object {
        fun decode(value: String) = Json.decodeFromString<SearchBackup>(value).validate()
    }
}
