package com.hippo.ehviewer.hitomi

import android.app.Application
import android.content.Context
import android.graphics.drawable.ColorDrawable
import com.hippo.ehviewer.R
import com.hippo.scene.SceneFragment
import org.robolectric.annotation.Implements
import org.robolectric.annotation.Implementation
import org.robolectric.shadow.api.Shadow
import com.hippo.ehviewer.ui.scene.gallery.list.GalleryListScene
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers
import xyz.quaver.pupil.bridge.PupilSearchOverlay
import xyz.quaver.pupil.bridge.PupilData
import xyz.quaver.pupil.settings
import xyz.quaver.pupil.util.DefaultQuery
import xyz.quaver.pupil.util.preferences

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, shadows = [ShadowSceneNavigation::class])
class TagBackNavigationTest {
    @Test fun `one back leaves tag results without clearing the query`() {
        val context = RuntimeEnvironment.getApplication()
        com.hippo.ehviewer.Settings.initialize(context)
        preferences = context.getSharedPreferences("tag_back_test", Context.MODE_PRIVATE)
        settings.init(context); DefaultQuery.init()
        var queryChanges = 0
        val callbacks = object : PupilSearchOverlay.Callbacks {
            override fun onQueryChanged(serialized: String?) { queryChanges++ }
            override fun onSortChanged() {}
            override fun onOpenGallery(id: Int) {}
            override fun onOpenMenu() {}
            override fun onSearchExpandedChange(expanded: Boolean) {}
        }
        for (tag in listOf("female:pregnant", "artist:example", "language:japanese")) {
            val overlay = PupilSearchOverlay(context, R.id.pupil_search_overlay, ColorDrawable(), true, callbacks)
            overlay.setQuery(PupilData.serializeTag(tag))
            val scene = GalleryListScene()
            ReflectionHelpers.setField(scene, "mPupilSearchOverlay", overlay)
            scene.onBackPressed()
            assertEquals("Tag result must close on its first Back: $tag", 1, Shadow.extract<ShadowSceneNavigation>(scene).exits)
            assertEquals("Back must not clear or resubmit the tag", 0, queryChanges)
            overlay.showFilters()
            assertTrue("Expanded search still handles its own Back", overlay.hasBackHandling())
        }
    }
}

@Implements(SceneFragment::class)
class ShadowSceneNavigation {
    var exits = 0
    @Implementation fun finish() { exits++ }
}
