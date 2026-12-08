package com.hippo.ehviewer.hitomi

import android.app.Activity
import android.app.Application
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsAnimation
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import com.hippo.ehviewer.R
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import xyz.quaver.pupil.bridge.SearchImeLifecycle

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ImeRetainedLifecycleTest {
    private fun view(): View {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().visible().get()
        val child = View(activity)
        activity.setContentView(FrameLayout(activity).apply { addView(child) })
        return child
    }
    @Test fun `a detached animation cannot leave a retained editor permanently animating`() {
        val view = view(); val lifecycle = SearchImeLifecycle()
        lifecycle.attach(view, R.id.pupil_search_overlay)
        val callback = view.rootView.getTag(R.id.pupil_search_overlay) as WindowInsetsAnimation.Callback
        callback.onPrepare(WindowInsetsAnimation(WindowInsets.Type.ime(), LinearInterpolator(), 200))
        assertTrue(lifecycle.animating)
        lifecycle.detach(); assertFalse(lifecycle.animating)
        lifecycle.attach(view, R.id.pupil_search_overlay); assertFalse(lifecycle.animating)
    }
    @Test fun `detaching an older owner preserves the current window callback`() {
        val view = view(); val old = SearchImeLifecycle(); val current = SearchImeLifecycle()
        old.attach(view, R.id.pupil_search_overlay)
        current.attach(view, R.id.pupil_search_overlay)
        val callback = view.rootView.getTag(R.id.pupil_search_overlay)
        old.detach()
        assertSame(callback, view.rootView.getTag(R.id.pupil_search_overlay))
    }
    private fun root(focused: Boolean = true): View = object : View(org.robolectric.RuntimeEnvironment.getApplication()) {
        override fun hasWindowFocus() = focused
    }
    @Test fun `a closed editor cancels late window IME preparation but an open editor allows it`() {
        val root = root(); var hides = 0
        val lifecycle = SearchImeLifecycle { hides++ }
        lifecycle.attach(root, R.id.pupil_search_overlay)
        val callback = root.getTag(R.id.pupil_search_overlay) as WindowInsetsAnimation.Callback
        callback.onPrepare(WindowInsetsAnimation(WindowInsets.Type.ime(), LinearInterpolator(), 200))
        assertEquals(1, hides)
        lifecycle.setInputExpected(true)
        callback.onPrepare(WindowInsetsAnimation(WindowInsets.Type.ime(), LinearInterpolator(), 200))
        assertEquals(1, hides)
        lifecycle.setInputExpected(false)
        assertEquals(2, hides)
    }
    @Test fun `a stale callback never hides the current owner IME`() {
        val root = root(); var hides = 0
        val old = SearchImeLifecycle { hides++ }
        old.attach(root, R.id.pupil_search_overlay)
        val stale = root.getTag(R.id.pupil_search_overlay) as WindowInsetsAnimation.Callback
        val current = SearchImeLifecycle { hides++ }
        current.setInputExpected(true)
        current.attach(root, R.id.pupil_search_overlay)
        stale.onPrepare(WindowInsetsAnimation(WindowInsets.Type.ime(), LinearInterpolator(), 200))
        old.setInputExpected(false)
        assertEquals(0, hides)
        assertFalse(old.animating)
    }
    @Test fun `an unfocused window never hides another windows IME`() {
        val root = root(false); var hides = 0
        val lifecycle = SearchImeLifecycle { hides++ }
        lifecycle.attach(root, R.id.pupil_search_overlay)
        (root.getTag(R.id.pupil_search_overlay) as WindowInsetsAnimation.Callback).onPrepare(WindowInsetsAnimation(WindowInsets.Type.ime(), LinearInterpolator(), 200))
        lifecycle.setInputExpected(false)
        assertEquals(0, hides)
    }
    @Test fun `native synchronous animation preparation cannot recursively hide IME`() {
        val root = root(); var hides = 0
        val animation = WindowInsetsAnimation(WindowInsets.Type.ime(), LinearInterpolator(), 200)
        val lifecycle = SearchImeLifecycle {
            hides++
            check(hides < 10) { "Reentrant native IME hide" }
            (root.getTag(R.id.pupil_search_overlay) as WindowInsetsAnimation.Callback).onPrepare(animation)
        }
        lifecycle.attach(root, R.id.pupil_search_overlay)
        lifecycle.setInputExpected(false)
        assertEquals(1, hides)
        // The guard must release for a later, separate late-show request.
        (root.getTag(R.id.pupil_search_overlay) as WindowInsetsAnimation.Callback).onPrepare(animation)
        assertEquals(2, hides)
    }
}
