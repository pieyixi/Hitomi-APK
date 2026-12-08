package com.hippo.ehviewer.hitomi

import android.app.Application
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import com.hippo.drawerlayout.DrawerLayout
import com.hippo.ehviewer.R
import com.hippo.ehviewer.Settings
import com.hippo.ehviewer.ui.MainActivity
import com.hippo.ehviewer.widget.EhDrawerLayout
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class DrawerIsolationTest {
    private fun host(): Triple<MainActivity, EhDrawerLayout, FrameLayout> {
        Settings.initialize(RuntimeEnvironment.getApplication())
        val activity = Robolectric.buildActivity(MainActivity::class.java).get()
        activity.setTheme(R.style.AppTheme_Main_Dark)
        val drawer = EhDrawerLayout(activity, null)
        drawer.addView(FrameLayout(activity), DrawerLayout.LayoutParams(-1, -1))
        val right = FrameLayout(activity).apply { id = R.id.right_drawer }
        drawer.addView(right, DrawerLayout.LayoutParams(-1, -1).apply { gravity = Gravity.RIGHT })
        ReflectionHelpers.callInstanceMethod<Void>(drawer, "onFinishInflate")
        drawer.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY))
        drawer.layout(0, 0, 1080, 1920)
        ReflectionHelpers.setField(activity, "mDrawerLayout", drawer)
        ReflectionHelpers.setField(activity, "mRightDrawer", right)
        return Triple(activity, drawer, right)
    }

    @Test fun `old search callbacks cannot unlock or open an empty right drawer`() {
        val (activity, drawer, right) = host()
        activity.setDrawerLockMode(DrawerLayout.LOCK_MODE_UNLOCKED, Gravity.RIGHT)
        assertEquals(DrawerLayout.LOCK_MODE_LOCKED_CLOSED, drawer.getDrawerLockMode(Gravity.RIGHT))
        activity.openDrawer(Gravity.RIGHT)
        activity.toggleDrawer(Gravity.RIGHT)
        assertFalse(drawer.isDrawerOpen(Gravity.RIGHT))
        assertFalse(drawer.isDrawersVisible)
        drawer.removeView(right)
        activity.closeDrawer(Gravity.RIGHT)
        activity.openDrawer(Gravity.RIGHT)
        assertFalse(drawer.isDrawerOpen(Gravity.RIGHT))
        assertFalse(drawer.isDrawersVisible)
    }

    @Test fun `a populated download label drawer remains usable`() {
        val (activity, drawer, right) = host()
        right.addView(View(activity))
        activity.setDrawerLockMode(DrawerLayout.LOCK_MODE_UNLOCKED, Gravity.RIGHT)
        assertEquals(DrawerLayout.LOCK_MODE_UNLOCKED, drawer.getDrawerLockMode(Gravity.RIGHT))
        activity.openDrawer(Gravity.RIGHT)
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(1))
        assertTrue(drawer.isDrawersVisible)
    }
    @Test fun `legacy saved open state cannot resurrect removed bookmarks`() {
        val (_, drawer, _) = host()
        val saved = ReflectionHelpers.callInstanceMethod<android.os.Bundle>(drawer, "onSaveInstanceState")
        saved.putInt("right_lock_mode", DrawerLayout.LOCK_MODE_UNLOCKED)
        saved.putInt("opened_drawer", Gravity.RIGHT)
        ReflectionHelpers.callInstanceMethod<Void>(drawer, "onRestoreInstanceState",
            ReflectionHelpers.ClassParameter.from(android.os.Parcelable::class.java, saved))
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(1))
        assertEquals(DrawerLayout.LOCK_MODE_LOCKED_CLOSED, drawer.getDrawerLockMode(Gravity.RIGHT))
        assertFalse(drawer.isDrawerOpen(Gravity.RIGHT))
        assertFalse(drawer.isDrawersVisible)
    }

}
