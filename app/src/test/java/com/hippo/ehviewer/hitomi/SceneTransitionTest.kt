package com.hippo.ehviewer.hitomi

import android.app.Activity
import android.os.Bundle
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.fragment.app.FragmentContainerView
import com.hippo.ehviewer.EhApplication
import com.hippo.ehviewer.R
import com.hippo.ehviewer.Settings
import com.hippo.scene.Announcer
import com.hippo.scene.SceneFragment
import com.hippo.scene.StageActivity
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Duration

/** Executes real fragment transactions and view lifecycles, not just XML alpha arithmetic. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = SceneTransitionTest.App::class)
class SceneTransitionTest {
    class App : EhApplication() {
        override fun onCreate() { Settings.initialize(this) }
    }
    class Stage : StageActivity() {
        var returnRootToHome = false
        override fun onRootSceneBack(scene: SceneFragment): Boolean {
            if (!returnRootToHome || scene is Home) return false
            switchRootScene("home", Announcer(Home::class.java))
            return true
        }
        override fun getThemeResId(theme: Int) = R.style.AppTheme_Dark
        override fun getContainerViewId() = R.id.fragment_container
        override fun getLaunchAnnouncer(): Announcer? = null
        fun saveForTest(out: Bundle) { super.onSaveInstanceState(out) }
        fun resumeForTest() { super.onResumeFragments() }
        override fun onCreate2(state: Bundle?) {
            setContentView(FragmentContainerView(this).apply { id = R.id.fragment_container })
        }
    }
    open class Page : SceneFragment() {
        var creations = 0
        override fun onCreateView(inflater: LayoutInflater, parent: ViewGroup?, state: Bundle?): View {
            creations++
            return TextView(requireContext()).apply { text = javaClass.simpleName }
        }
    }
    class Home : Page()
    class SettingsPage : Page()
    class History : Page()
    class Detail : Page()
    class Info : Page()
    class Deep : Page()

    private fun settle() { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500)) }
    private fun stage(): Stage {
        listOf(Home::class.java, SettingsPage::class.java, History::class.java, Detail::class.java, Info::class.java, Deep::class.java)
            .forEach { StageActivity.registerLaunchMode(it, SceneFragment.LAUNCH_MODE_STANDARD) }
        return Robolectric.buildActivity(Stage::class.java).setup().visible().get()
    }
    private inline fun <reified T : Page> top(stage: Stage) = stage.supportFragmentManager.fragments.filterIsInstance<T>().last { !it.isHidden && !it.isDetached }

    @Test fun `return reuses the previous page view and removes the departed page`() {
        val stage = stage()
        stage.switchRootScene("home", Announcer(Home::class.java)); settle()
        val home = top<Home>(stage); val view = home.requireView()
        stage.startScene(Announcer(Detail::class.java)); settle()
        val detail = top<Detail>(stage)
        assertTrue(home.isHidden); assertSame(view, home.view)
        detail.finish(); settle()
        assertSame(view, home.view); assertEquals(1, home.creations)
        assertEquals(1f, home.requireView().alpha, .001f)
        assertFalse(home.isHidden); assertFalse(detail.isAdded); assertEquals(1, stage.sceneCount)
    }

    @Test fun `root tabs have a bounded cache and no hidden back stack`() {
        val stage = stage()
        stage.switchRootScene("home", Announcer(Home::class.java)); settle()
        val home = top<Home>(stage)
        stage.switchRootScene("settings", Announcer(SettingsPage::class.java)); settle()
        stage.switchRootScene("home", Announcer(Home::class.java)); settle()
        assertSame(home, top<Home>(stage)); assertEquals(1, home.creations)
        stage.switchRootScene("history", Announcer(History::class.java)); settle()
        assertEquals(1, stage.sceneCount)
        assertTrue(stage.supportFragmentManager.fragments.size <= 2)
        assertEquals(1, stage.supportFragmentManager.fragments.count { !it.isHidden && !it.isDetached })
    }

    @Test fun `cached root content stays opaque throughout the first frames of a switch`() {
        val stage=stage()
        stage.switchRootScene("home",Announcer(Home::class.java));settle()
        val home=top<Home>(stage);val surface=home.requireView()
        stage.switchRootScene("settings",Announcer(SettingsPage::class.java));settle()
        stage.switchRootScene("home",Announcer(Home::class.java))
        repeat(8) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16))
            assertSame(surface,home.requireView())
            assertEquals(View.VISIBLE,surface.visibility)
            assertEquals(1f,surface.alpha,.001f)
        }
    }

    @Test fun `consecutive requests resolve to the last root without orphaned views`() {
        val stage = stage()
        repeat(8) {
            stage.switchRootScene("home", Announcer(Home::class.java))
            stage.switchRootScene("settings", Announcer(SettingsPage::class.java))
        }
        settle()
        assertEquals(SettingsPage::class.java, stage.topSceneClass)
        assertEquals(1, stage.sceneCount)
        assertEquals(1, stage.supportFragmentManager.fragments.count { !it.isHidden && !it.isDetached })
        assertTrue(stage.supportFragmentManager.fragments.size <= 2)
    }

    @Test fun `deep navigation releases older non root views and returns correctly`() {
        val stage = stage()
        stage.switchRootScene("home", Announcer(Home::class.java)); settle()
        stage.startScene(Announcer(Detail::class.java)); settle()
        val detail = top<Detail>(stage)
        stage.startScene(Announcer(Info::class.java)); settle()
        stage.startScene(Announcer(Deep::class.java)); settle()
        assertNull(detail.view)
        top<Deep>(stage).finish(); settle()
        top<Info>(stage).finish(); settle()
        assertFalse(top<Detail>(stage).isHidden)
        assertEquals(2, stage.sceneCount)
    }

    @Test fun `saved state defers a navigation request until resume`() {
        val stage = stage()
        stage.switchRootScene("home", Announcer(Home::class.java)); settle()
        val state = Bundle()
        stage.saveForTest(state)
        stage.switchRootScene("settings", Announcer(SettingsPage::class.java)); settle()
        assertEquals(Home::class.java, stage.topSceneClass)
        stage.resumeForTest()
        stage.switchRootScene("history", Announcer(History::class.java)); settle()
        assertEquals(History::class.java, stage.topSceneClass)
        assertEquals(1, stage.sceneCount)
    }
    class PreferencePage : androidx.preference.PreferenceFragmentCompat() {
        override fun onCreatePreferences(state: Bundle?, root: String?) { preferenceScreen = preferenceManager.createPreferenceScreen(requireContext()) }
    }
    class OtherPreferencePage : androidx.preference.PreferenceFragmentCompat() {
        override fun onCreatePreferences(state: Bundle?, root: String?) { preferenceScreen = preferenceManager.createPreferenceScreen(requireContext()) }
    }

    @Test fun `settings parent view survives opening and returning from a real child fragment`() {
        val stage = stage()
        val cls = com.hippo.ehviewer.ui.scene.SettingsScene::class.java
        StageActivity.registerLaunchMode(cls, SceneFragment.LAUNCH_MODE_SINGLE_TASK)
        stage.switchRootScene("settings", Announcer(cls)); settle()
        val settings = stage.supportFragmentManager.fragments.filterIsInstance<com.hippo.ehviewer.ui.scene.SettingsScene>().single()
        val parent = settings.childFragmentManager.findFragmentById(R.id.settings) as androidx.preference.PreferenceFragmentCompat
        val view = parent.requireView()
        assertTrue((view as ViewGroup).isTransitionGroup)
        val preference = androidx.preference.Preference(stage).apply { fragment = PreferencePage::class.java.name; title = "Child" }
        assertTrue(settings.onPreferenceStartFragment(parent, preference)); settle()
        assertTrue(parent.isHidden); assertSame(view, parent.view)
        settings.onBackPressed(); settle()
        assertSame(view, parent.view); assertFalse(parent.isHidden)
        assertEquals(0, settings.childFragmentManager.backStackEntryCount)
        val child = settings.childFragmentManager.fragments.filterIsInstance<PreferencePage>().single()
        val childView = child.requireView()
        assertSame(parent, settings.childFragmentManager.primaryNavigationFragment)
        assertTrue(settings.onPreferenceStartFragment(parent, preference)); settle()
        assertSame(child, settings.childFragmentManager.primaryNavigationFragment)
        assertSame(childView, child.view)
        settings.onBackPressed(); settle()
        val other = androidx.preference.Preference(stage).apply { fragment = OtherPreferencePage::class.java.name; title = "Other" }
        assertTrue(settings.onPreferenceStartFragment(parent, other)); settle()
        assertNull(child.view)
        assertEquals(2, settings.childFragmentManager.fragments.size)
        assertTrue(settings.childFragmentManager.primaryNavigationFragment is OtherPreferencePage)
        settings.onBackPressed(); settle()
        assertSame(parent, settings.childFragmentManager.primaryNavigationFragment)
    }

    @Test fun `back during settings preparation cancels the child without exiting the settings root`() {
        val stage = stage()
        val cls = com.hippo.ehviewer.ui.scene.SettingsScene::class.java
        StageActivity.registerLaunchMode(cls, SceneFragment.LAUNCH_MODE_SINGLE_TASK)
        stage.switchRootScene("settings", Announcer(cls)); settle()
        val settings = stage.supportFragmentManager.fragments.filterIsInstance<com.hippo.ehviewer.ui.scene.SettingsScene>().single()
        val parent = settings.childFragmentManager.primaryNavigationFragment as androidx.preference.PreferenceFragmentCompat
        val preference = androidx.preference.Preference(stage).apply { fragment = PreferencePage::class.java.name; title = "Child" }
        settings.onPreferenceStartFragment(parent, preference)
        settings.onBackPressed(); settle()
        assertEquals(0, settings.childFragmentManager.backStackEntryCount)
        assertSame(parent, settings.childFragmentManager.primaryNavigationFragment)
        assertFalse(parent.isHidden); assertEquals(1, stage.sceneCount)
    }

    @Test fun `settings transactions can reverse before the incoming animation finishes`() {
        val stage = stage()
        val cls = com.hippo.ehviewer.ui.scene.SettingsScene::class.java
        StageActivity.registerLaunchMode(cls, SceneFragment.LAUNCH_MODE_SINGLE_TASK)
        stage.switchRootScene("settings", Announcer(cls)); settle()
        val settings = stage.supportFragmentManager.fragments.filterIsInstance<com.hippo.ehviewer.ui.scene.SettingsScene>().single()
        val parent = settings.childFragmentManager.primaryNavigationFragment as androidx.preference.PreferenceFragmentCompat
        val preference = androidx.preference.Preference(stage).apply { fragment = PreferencePage::class.java.name; title = "Child" }
        repeat(10) {
            settings.onPreferenceStartFragment(parent, preference)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(80))
            settings.onBackPressed()
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(80))
            assertSame(parent, settings.childFragmentManager.primaryNavigationFragment)
            assertFalse(parent.isHidden)
        }
        settle()
        assertEquals(0, settings.childFragmentManager.backStackEntryCount)
        assertEquals(1, stage.sceneCount)
        assertEquals(2, settings.childFragmentManager.fragments.size)
    }

    @Test fun `cancelled predictive back restores the exact current page`() {
        val stage = stage()
        stage.switchRootScene("home", Announcer(Home::class.java)); settle()
        val home = top<Home>(stage)
        stage.startScene(Announcer(Detail::class.java)); settle()
        val detail = top<Detail>(stage); val front = detail.requireView()
        front.layout(0, 0, 1080, 1800)
        val event = androidx.activity.BackEventCompat(0f, 120f, .6f, androidx.activity.BackEventCompat.EDGE_LEFT)
        stage.onBackPressedDispatcher.dispatchOnBackStarted(event)
        stage.onBackPressedDispatcher.dispatchOnBackProgressed(event)
        assertEquals(1f, front.scaleX, .001f)
        assertTrue(front.translationX > 0f)
        assertEquals(View.VISIBLE, home.requireView().visibility)
        stage.onBackPressedDispatcher.dispatchOnBackCancelled(); settle()
        assertEquals(1f, front.scaleX, .001f); assertEquals(0f, front.translationX, .001f)
        assertTrue(home.isHidden); assertEquals(View.GONE, home.requireView().visibility)
        assertEquals(2, stage.sceneCount)
    }

    @Test fun `committed predictive back returns once without another animated push`() {
        val stage = stage()
        stage.switchRootScene("home", Announcer(Home::class.java)); settle()
        val home = top<Home>(stage)
        stage.startScene(Announcer(Detail::class.java)); settle()
        val event = androidx.activity.BackEventCompat(0f, 120f, .8f, androidx.activity.BackEventCompat.EDGE_LEFT)
        stage.onBackPressedDispatcher.dispatchOnBackStarted(event)
        stage.onBackPressedDispatcher.dispatchOnBackProgressed(event)
        stage.onBackPressedDispatcher.onBackPressed(); settle()
        assertEquals(1, stage.sceneCount); assertSame(home, top<Home>(stage))
        assertEquals(1f, home.requireView().alpha, .001f)
    }

    @Test fun `predictive commit never resets the departing surface before transaction removal`() {
        val stage = stage()
        stage.switchRootScene("home", Announcer(Home::class.java)); settle()
        stage.startScene(Announcer(Detail::class.java)); settle()
        val front = top<Detail>(stage).requireView()
        front.layout(0, 0, 1080, 1800)
        val event = androidx.activity.BackEventCompat(0f, 120f, .8f, androidx.activity.BackEventCompat.EDGE_LEFT)
        stage.onBackPressedDispatcher.dispatchOnBackStarted(event)
        stage.onBackPressedDispatcher.dispatchOnBackProgressed(event)
        val position = front.translationX
        assertTrue(position > 0f)
        assertEquals(1f, front.scaleX, .001f)
        stage.onBackPressedDispatcher.onBackPressed()
        assertEquals("No position reset before the asynchronous remove", position, front.translationX, .001f)
        settle(); assertEquals(1, stage.sceneCount)
    }

    @Test fun `back on a tab root returns to home while home remains the exit boundary`() {
        val stage = stage(); stage.returnRootToHome = true
        stage.switchRootScene("home", Announcer(Home::class.java)); settle()
        val view = top<Home>(stage).requireView()
        stage.switchRootScene("settings", Announcer(SettingsPage::class.java)); settle()
        stage.onBackPressed(); settle()
        assertFalse(stage.isFinishing)
        assertEquals(Home::class.java, stage.topSceneClass)
        assertSame(view, top<Home>(stage).requireView())
        assertEquals(1, stage.sceneCount)
        stage.onBackPressed(); settle(); assertTrue(stage.isFinishing)
    }

    private fun settingsWithChild(): Pair<Stage, com.hippo.ehviewer.ui.scene.SettingsScene> {
        val stage = stage()
        val cls = com.hippo.ehviewer.ui.scene.SettingsScene::class.java
        StageActivity.registerLaunchMode(cls, SceneFragment.LAUNCH_MODE_SINGLE_TASK)
        stage.switchRootScene("settings", Announcer(cls)); settle()
        val settings = stage.supportFragmentManager.fragments.filterIsInstance<com.hippo.ehviewer.ui.scene.SettingsScene>().single()
        val parent = settings.childFragmentManager.primaryNavigationFragment as androidx.preference.PreferenceFragmentCompat
        val pref = androidx.preference.Preference(stage).apply { fragment = PreferencePage::class.java.name; title = "Child" }
        settings.onPreferenceStartFragment(parent, pref); settle()
        settings.childFragmentManager.primaryNavigationFragment!!.requireView().layout(0, 0, 1080, 1800)
        return stage to settings
    }

    @Test fun `settings gesture cancel restores original size opacity and child stack`() {
        val (stage, settings) = settingsWithChild()
        val child = settings.childFragmentManager.primaryNavigationFragment!!
        val front = child.requireView()
        val headers = settings.childFragmentManager.findFragmentByTag("settings:headers")!!
        val event = androidx.activity.BackEventCompat(0f, 120f, .6f, androidx.activity.BackEventCompat.EDGE_RIGHT)
        stage.onBackPressedDispatcher.dispatchOnBackStarted(event)
        stage.onBackPressedDispatcher.dispatchOnBackProgressed(event)
        assertTrue(front.translationX > 0f)
        assertEquals(1f, front.scaleX, .001f)
        assertEquals(1f, front.scaleY, .001f)
        assertEquals(View.VISIBLE, headers.requireView().visibility)
        stage.onBackPressedDispatcher.dispatchOnBackCancelled(); settle()
        assertSame(child, settings.childFragmentManager.primaryNavigationFragment)
        assertEquals(1, settings.childFragmentManager.backStackEntryCount)
        assertEquals(0f, front.translationX, .001f)
        assertEquals(1f, front.alpha, .001f)
        assertEquals(View.GONE, headers.requireView().visibility)
    }

    @Test fun `settings gesture commit keeps position until hide and never replays a slide`() {
        val (stage, settings) = settingsWithChild()
        val child = settings.childFragmentManager.primaryNavigationFragment!!
        val front = child.requireView()
        val event = androidx.activity.BackEventCompat(0f, 120f, .7f, androidx.activity.BackEventCompat.EDGE_RIGHT)
        stage.onBackPressedDispatcher.dispatchOnBackStarted(event)
        stage.onBackPressedDispatcher.dispatchOnBackProgressed(event)
        val position = front.translationX
        assertTrue(position > 0f)
        stage.onBackPressedDispatcher.onBackPressed()
        assertEquals(position, front.translationX, .001f)
        settle()
        assertEquals(0, settings.childFragmentManager.backStackEntryCount)
        assertEquals(View.GONE, front.visibility)
        assertEquals(0f, front.translationX, .001f)
        assertEquals(1f, front.alpha, .001f)
        assertEquals(1f, settings.childFragmentManager.primaryNavigationFragment!!.requireView().scaleX, .001f)
        assertFalse(stage.isFinishing)
    }

    @Test fun `settings held back gesture keeps its parent visible and reverses without a pop`() {
        val (stage, settings) = settingsWithChild()
        val front = settings.childFragmentManager.primaryNavigationFragment!!.requireView()
        val headers = settings.childFragmentManager.findFragmentByTag("settings:headers")!!.requireView()
        fun event(p: Float) = androidx.activity.BackEventCompat(0f, 120f, p, androidx.activity.BackEventCompat.EDGE_RIGHT)
        stage.onBackPressedDispatcher.dispatchOnBackStarted(event(0f))
        stage.onBackPressedDispatcher.dispatchOnBackProgressed(event(.15f))
        val earlyAlpha = front.alpha
        val earlyPosition = front.translationX
        assertTrue(earlyAlpha in .01f.. .99f)
        assertEquals(1f, headers.alpha, .001f)
        stage.onBackPressedDispatcher.dispatchOnBackProgressed(event(.35f))
        assertTrue(front.alpha > 0f)
        assertEquals(1f, headers.alpha, .001f)
        stage.onBackPressedDispatcher.dispatchOnBackProgressed(event(.8f))
        assertEquals(0f, front.alpha, .001f)
        assertEquals(1f, headers.alpha, .001f)
        assertTrue(headers.translationX < 0f)
        stage.onBackPressedDispatcher.dispatchOnBackProgressed(event(.15f))
        assertEquals(earlyAlpha, front.alpha, .001f)
        assertEquals(earlyPosition, front.translationX, .001f)
        assertEquals(1f, headers.alpha, .001f)
        assertEquals(1, settings.childFragmentManager.backStackEntryCount)
        stage.onBackPressedDispatcher.dispatchOnBackCancelled(); settle()
        assertEquals(1f, front.alpha, .001f)
        assertEquals(View.GONE, headers.visibility)
    }

    @Test fun `released page exit continues from the finger position to the full window edge`() {
        val stage = stage()
        stage.switchRootScene("home", Announcer(Home::class.java)); settle()
        stage.startScene(Announcer(Detail::class.java)); settle()
        val detail = top<Detail>(stage); val page = detail.requireView()
        page.layout(0, 0, 1080, 1800); page.translationX = -240f
        val animator = detail.onCreateAnimator(0, false, R.animator.page_return_exit) as android.animation.ObjectAnimator
        animator.start(); animator.setCurrentFraction(.5f)
        assertTrue(page.translationX < -240f && page.translationX > -1080f)
        assertEquals(1f, page.scaleX, .001f)
        animator.end()
        assertEquals(-1080f, page.translationX, .001f)
    }

    @Test fun `hidden settings child never intercepts back from another root`() {
        val (stage, settings) = settingsWithChild()
        stage.switchRootScene("home", Announcer(Home::class.java)); settle()
        stage.onBackPressedDispatcher.onBackPressed(); settle()
        assertTrue(stage.isFinishing)
        assertEquals(1, settings.childFragmentManager.backStackEntryCount)
    }

    open class PolicyPage : com.hippo.ehviewer.ui.scene.BaseScene() {
        override fun onCreateView2(inflater: LayoutInflater, parent: ViewGroup?, state: Bundle?): View = TextView(requireContext())
        fun canChangeWindowPolicy() = isCurrentScene()
    }
    class PolicyOther : PolicyPage()

    @Test fun `only the active retained page owns window and drawer policy`() {
        StageActivity.registerLaunchMode(PolicyPage::class.java, SceneFragment.LAUNCH_MODE_STANDARD)
        StageActivity.registerLaunchMode(PolicyOther::class.java, SceneFragment.LAUNCH_MODE_STANDARD)
        val stage = stage()
        stage.switchRootScene("policy-home", Announcer(PolicyPage::class.java)); settle()
        val hidden = stage.supportFragmentManager.fragments.filterIsInstance<PolicyPage>().single()
        assertTrue(hidden.canChangeWindowPolicy())
        stage.switchRootScene("policy-other", Announcer(PolicyOther::class.java)); settle()
        val active = stage.supportFragmentManager.fragments.filterIsInstance<PolicyOther>().single()
        assertFalse(hidden.canChangeWindowPolicy()); assertTrue(active.canChangeWindowPolicy())
        stage.switchRootScene("policy-home", Announcer(PolicyPage::class.java)); settle()
        assertTrue(hidden.canChangeWindowPolicy()); assertFalse(active.canChangeWindowPolicy())
    }
    class DrawerPage : PolicyPage() {
        var drawerCreates = 0
        var drawerDestroys = 0
        override fun hasDrawerView() = true
        override fun onCreateDrawerView(inflater: LayoutInflater, parent: ViewGroup?, state: Bundle?): View {
            drawerCreates++; return TextView(requireContext())
        }
        override fun onDestroyDrawerView() { drawerDestroys++ }
    }
    @Test fun `drawer content is created once on demand and released with the page view`() {
        StageActivity.registerLaunchMode(DrawerPage::class.java, SceneFragment.LAUNCH_MODE_STANDARD)
        val stage = stage()
        stage.switchRootScene("drawer", Announcer(DrawerPage::class.java)); settle()
        val page = stage.supportFragmentManager.fragments.filterIsInstance<DrawerPage>().single()
        assertEquals(0, page.drawerCreates)
        val first = page.createDrawerView(LayoutInflater.from(stage), null, null)
        assertSame(first, page.createDrawerView(LayoutInflater.from(stage), null, null))
        assertEquals(1, page.drawerCreates)
        stage.switchRootScene("home", Announcer(Home::class.java)); settle()
        stage.switchRootScene("history", Announcer(History::class.java)); settle()
        assertNull(page.view); assertEquals(1, page.drawerDestroys)
    }

}
