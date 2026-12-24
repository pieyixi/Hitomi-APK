package app.hitomi.integration

import android.app.Application
import android.content.Context
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import app.hitomi.engine.hitomi.SearchQuery
import app.hitomi.engine.util.DefaultQuery
import app.hitomi.engine.util.Preferences
import app.hitomi.engine.util.preferences

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class BlockOnlyFiltersTest {
    private val yaoi = SearchQuery.Tag("male", "yaoi")

    @Before fun setup() {
        preferences = RuntimeEnvironment.getApplication().getSharedPreferences("block_only_test", Context.MODE_PRIVATE)
        Preferences.edit().clear().commit()
    }

    @Test fun `fresh default excludes only yaoi`() {
        DefaultQuery.init()
        assertEquals(listOf(yaoi), DefaultQuery.bannedTags)
        assertTrue(DefaultQuery.requiredTags.isEmpty())
        assertEquals(SearchQuery.Not(yaoi), DefaultQuery.apply(null))
    }

    @Test fun `upgrade removes legacy presets and required terms but preserves language custom blocks and ordinary query`() {
        Preferences["default_query"] = """["language:japanese","artist:old required","-female:guro","-male:guro","-female:loli","-male:shota","-female:glasses"]"""
        DefaultQuery.init()
        val normal = SearchQuery.Tag("artist", "current search")
        assertEquals(SearchQuery.And(listOf(normal, SearchQuery.Tag("language", "japanese"),
            SearchQuery.Not(SearchQuery.Tag("female", "glasses")), SearchQuery.Not(yaoi))), DefaultQuery.apply(normal))
        assertTrue(DefaultQuery.requiredTags.isEmpty())
        assertFalse(DefaultQuery.signature.contains("old required"))
    }

    @Test fun `removing default block remains removed after reopening`() {
        DefaultQuery.init()
        DefaultQuery.unban(yaoi)
        DefaultQuery.init()
        assertTrue(DefaultQuery.bannedTags.isEmpty())
        assertNull(DefaultQuery.apply(null))
    }

    @Test fun `old backup cannot reactivate hidden required conditions`() {
        DefaultQuery.init()
        Preferences["default_query"] = """["artist:old required","-female:glasses"]"""
        DefaultQuery.init()
        assertEquals(SearchQuery.Not(SearchQuery.Tag("female", "glasses")), DefaultQuery.apply(null))
        assertTrue(DefaultQuery.requiredTags.isEmpty())
        assertFalse(DefaultQuery.signature.contains("old required"))
    }
}
