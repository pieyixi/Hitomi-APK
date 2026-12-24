package app.hitomi.engine.bridge

import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test
import app.hitomi.engine.hitomi.SearchQuery
import app.hitomi.engine.hitomi.SortMode
import app.hitomi.engine.util.Watch

class SearchBackupTest {
    private val query = SearchQuery.And(listOf(SearchQuery.Tag("artist", "sample author"), SearchQuery.Not(SearchQuery.Tag("language", "english"))))
    private val backup = SearchBackup(perPage = 25, simplifiedSearch = false, tagTranslation = "zh", maxRequests = 8,
        defaults = listOf("language:japanese", "-tag:sample"), favoriteTags = emptyList(), readLater = listOf(123, 456),
        histories = listOf(789), searchHistory = listOf(query), watches = listOf(Watch(query, listOf(123), 100, 2)), query = query, sort = SortMode.DATE_ADDED)
    @Test fun `nested query and HitomiEngine collections survive backup round trip`() {
        assertEquals(backup, SearchBackup.decode(Json.encodeToString(SearchBackup.serializer(), backup)))
    }
    @Test fun `invalid restored search values are rejected before stores are touched`() {
        for (invalid in listOf(backup.copy(version = 9), backup.copy(perPage = 0), backup.copy(maxRequests = -1), backup.copy(tagTranslation = "bad"), backup.copy(readLater = listOf(-5)))) {
            assertThrows(IllegalArgumentException::class.java) { SearchBackup.decode(Json.encodeToString(SearchBackup.serializer(), invalid)) }
        }
    }
    @Test fun `corrupt nested search data is rejected`() {
        assertThrows(IllegalArgumentException::class.java) { SearchBackup.decode("""{"query":{"type":"unknown"}}""") }
    }
}
