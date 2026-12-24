package com.hippo.ehviewer.hitomi

import android.app.Application
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import androidx.activity.OnBackPressedCallback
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
class DrawerBackRegressionTest {
    private fun host(): Triple<MainActivity, EhDrawerLayout, View> {
        Settings.initialize(RuntimeEnvironment.getApplication())
        val activity = Robolectric.buildActivity(MainActivity::class.java).get()
        activity.setTheme(R.style.AppTheme_Main_Dark)
        val drawer = EhDrawerLayout(activity, null)
        drawer.addView(FrameLayout(activity), DrawerLayout.LayoutParams(-1, -1))
        val left = FrameLayout(activity)
        drawer.addView(left, DrawerLayout.LayoutParams(400, -1).apply { gravity = Gravity.LEFT })
        val right = FrameLayout(activity).apply { id = R.id.right_drawer }
        drawer.addView(right, DrawerLayout.LayoutParams(400, -1).apply { gravity = Gravity.RIGHT })
        ReflectionHelpers.callInstanceMethod<Void>(drawer, "onFinishInflate")
        drawer.measure(
            View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY),
        )
        drawer.layout(0, 0, 1080, 1920)
        ReflectionHelpers.setField(activity, "mDrawerLayout", drawer)
        ReflectionHelpers.setField(activity, "mRightDrawer", right)
        return Triple(activity, drawer, left)
    }

    private fun drawerBack(activity: MainActivity): OnBackPressedCallback =
        ReflectionHelpers.getField(activity, "drawerBack")

    @Test fun `brief left edge peek returning to zero disables drawer back without onDrawerClosed`() {
        val (activity, drawer, left) = host()
        val callback = drawerBack(activity)

        ReflectionHelpers.setField(drawer, "mLeftPercent", 0.05f)
        activity.onDrawerSlide(left, 0.05f)
        assertTrue(callback.isEnabled)

        // Simulate releasing below the open threshold: DrawerLayout sends percent=0
        // and state=IDLE, but skips onDrawerClosed when mLeftOpened was false.
        ReflectionHelpers.setField(drawer, "mLeftPercent", 0f)
        activity.onDrawerSlide(left, 0f)
        activity.onDrawerStateChanged(left, 0)
        assertFalse(callback.isEnabled)
    }

    @Test fun `stale enabled drawer back disables itself and falls through when drawers are closed`() {
        val (activity, drawer, left) = host()
        val callback = drawerBack(activity)
        var fallbackInvoked = false
        activity.onBackPressedDispatcher.addCallback(object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                fallbackInvoked = true
            }
        })

        ReflectionHelpers.setField(drawer, "mLeftPercent", 0.05f)
        activity.onDrawerSlide(left, 0.05f)
        assertTrue(callback.isEnabled)

        ReflectionHelpers.setField(drawer, "mLeftPercent", 0f)
        callback.handleOnBackPressed()
        assertFalse(callback.isEnabled)
        assertTrue(fallbackInvoked)
    }

    @Test fun `closing right drawer keeps drawer back enabled while left drawer remains visible`() {
        val (activity, drawer, left) = host()
        val right: View = ReflectionHelpers.getField(activity, "mRightDrawer")
        val callback = drawerBack(activity)

        ReflectionHelpers.setField(drawer, "mLeftPercent", 1f)
        activity.onDrawerOpened(left)
        assertTrue(callback.isEnabled)

        ReflectionHelpers.setField(drawer, "mRightPercent", 0f)
        activity.onDrawerClosed(right)
        assertTrue(callback.isEnabled)

        ReflectionHelpers.setField(drawer, "mLeftPercent", 0f)
        activity.onDrawerClosed(left)
        assertFalse(callback.isEnabled)
    }
}
