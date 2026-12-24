package xyz.quaver.pupil.bridge

import android.os.Build
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsAnimation
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf

/** 只协调本窗口的输入法退场，不延迟搜索面板收起。 */
class SearchImeLifecycle(private val hideUnexpectedIme: (View) -> Unit = { root ->
    if (Build.VERSION.SDK_INT >= 30) androidx.core.view.SoftwareKeyboardControllerCompat(root).hide()
}) {
    var visible by mutableStateOf(false)
        private set
    var animating by mutableStateOf(false)
        private set
    private var decor: View? = null
    private var callback: Any? = null
    private var ownerKey = 0
    private var inputExpected = false
    private var hidingIme = false

    private fun hideIme(root: View) {
        // Android 11 dispatches onPrepare synchronously from hide(). A nested
        // hide would start another animation and recurse until stack overflow.
        if (hidingIme) return
        hidingIme = true
        try { hideUnexpectedIme(root) } finally { hidingIme = false }
    }

    fun setInputExpected(expected: Boolean) {
        inputExpected = expected
        val root = decor ?: return
        if (!expected && callback != null && root.getTag(ownerKey) === callback && root.hasWindowFocus()) hideIme(root)
    }

    fun attach(view: View, key: Int) {
        if (Build.VERSION.SDK_INT < 30) return
        val root = view.rootView
        decor = root
        animating = false
        ownerKey = key
        visible = root.rootWindowInsets?.isVisible(WindowInsets.Type.ime()) == true
        val observer = object : WindowInsetsAnimation.Callback(DISPATCH_MODE_CONTINUE_ON_SUBTREE) {
            override fun onPrepare(animation: WindowInsetsAnimation) {
                if (root.getTag(key) !== this) return
                if (animation.typeMask and WindowInsets.Type.ime() != 0) {
                    animating = true
                    // The IME service can acknowledge an old focus request after
                    // the panel has closed. Cancel it at window-animation prepare,
                    // independently of the retired Compose input connection.
                    if (!inputExpected && root.hasWindowFocus()) hideIme(root)
                }
            }

            override fun onProgress(insets: WindowInsets, runningAnimations: MutableList<WindowInsetsAnimation>): WindowInsets = insets

            override fun onEnd(animation: WindowInsetsAnimation) {
                if (root.getTag(key) !== this) return
                if (animation.typeMask and WindowInsets.Type.ime() != 0) {
                    visible = root.rootWindowInsets?.isVisible(WindowInsets.Type.ime()) == true
                    animating = false
                    if (!inputExpected && visible && root.hasWindowFocus()) hideIme(root)
                }
            }
        }
        callback = observer
        root.setTag(key, observer)
        root.setWindowInsetsAnimationCallback(observer)
        if (!inputExpected && visible && root.hasWindowFocus()) hideIme(root)
    }

    fun detach() {
        if (Build.VERSION.SDK_INT >= 30) decor?.let { root ->
            // 多个列表场景共用窗口；旧场景离场不能移除新场景的观察器。
            if (root.getTag(ownerKey) === callback) {
                root.setWindowInsetsAnimationCallback(null)
                root.setTag(ownerKey, null)
            }
        }
        decor = null
        callback = null
        animating = false
        visible = false
    }
}

val LocalSearchImeLifecycle = staticCompositionLocalOf<SearchImeLifecycle?> { null }
