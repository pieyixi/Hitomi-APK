package xyz.quaver.pupil.bridge

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.View
import android.view.ViewGroup
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import android.os.Trace

internal class BackdropRequest {
    private val cancelled = AtomicBoolean(false)
    fun cancel() { cancelled.set(true) }
    fun isCancelled() = cancelled.get()
}
private val backdropWorker = Executors.newSingleThreadExecutor { runnable -> Thread(runnable, "Hitomi-Backdrop").apply { isDaemon = true } }
private val backdropMain = Handler(Looper.getMainLooper())

/** Copy on the window thread; blur on a serial worker, with cancellation before delivery. */
internal fun captureSearchBackdrop(overlay: View, onReady: (Bitmap?) -> Unit): BackdropRequest {
    val request = BackdropRequest()
    fun failed(): BackdropRequest { onReady(null); return request }
    val parent = overlay.parent as? ViewGroup ?: return failed()
    if (parent.width <= 0 || parent.height <= 0) return failed()
    fun blur(bitmap: Bitmap) {
        backdropWorker.execute {
            if (request.isCancelled()) { bitmap.recycle(); return@execute }
            Trace.beginSection("Hitomi.searchBackdrop.blur")
            val ready = try { blurBackdrop(bitmap, request) } finally { Trace.endSection() }
            backdropMain.post {
                if (!request.isCancelled() && overlay.isAttachedToWindow) onReady(ready)
                else if (!ready.isRecycled) ready.recycle()
            }
        }
    }
    val width = (parent.width / 8).coerceAtLeast(1)
    val height = (parent.height / 8).coerceAtLeast(1)
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    if (Build.VERSION.SDK_INT >= 26) {
        var context: Context = overlay.context
        while (context is ContextWrapper && context !is Activity) context = context.baseContext
        val activity = context as? Activity ?: run {
            bitmap.recycle()
            return failed()
        }
        val location = IntArray(2)
        parent.getLocationInWindow(location)
        val rect = Rect(location[0], location[1], location[0] + parent.width, location[1] + parent.height)
        try {
            PixelCopy.request(activity.window, rect, bitmap, { result ->
                if (result == PixelCopy.SUCCESS) blur(bitmap) else { bitmap.recycle(); if (!request.isCancelled()) onReady(null) }
            }, Handler(Looper.getMainLooper()))
        } catch (_: IllegalArgumentException) {
            // 窗口已关闭或没有可复制的 Surface，不能让搜索因此闪退。
            bitmap.recycle()
            onReady(null)
        }
    } else {
        // API 23–25 不存在硬件 Bitmap，可以安全绘制当前列表的子视图。
        try {
            val canvas = Canvas(bitmap)
            canvas.scale(width.toFloat() / parent.width, height.toFloat() / parent.height)
            for (index in 0 until parent.childCount) {
                val child = parent.getChildAt(index)
                if (child === overlay || child.visibility != View.VISIBLE) continue
                canvas.save()
                canvas.translate(child.left.toFloat(), child.top.toFloat())
                child.draw(canvas)
                canvas.restore()
            }
            blur(bitmap)
        } catch (_: IllegalArgumentException) {
            bitmap.recycle()
            onReady(null)
        }
    }
    return request
}

private fun blurBackdrop(bitmap: Bitmap, request: BackdropRequest): Bitmap {
    val width = bitmap.width
    val height = bitmap.height
    // 小图上做三轮可分离均值模糊，再平滑放大，避免旧系统依赖 RenderEffect。
    var pixels = IntArray(width * height)
    bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
    repeat(3) {
        for (horizontal in listOf(true, false)) {
            if (request.isCancelled()) return bitmap
            val output = IntArray(pixels.size)
            val outer = if (horizontal) height else width
            val inner = if (horizontal) width else height
            for (line in 0 until outer) {
                fun color(at: Int): Int {
                    val point = at.coerceIn(0, inner - 1)
                    return pixels[if (horizontal) line * width + point else point * width + line]
                }
                var a = 0; var r = 0; var g = 0; var b = 0
                fun add(c: Int, sign: Int) {
                    a += (c ushr 24) * sign; r += (c ushr 16 and 255) * sign
                    g += (c ushr 8 and 255) * sign; b += (c and 255) * sign
                }
                for (offset in -3..3) add(color(offset), 1)
                for (point in 0 until inner) {
                    val index = if (horizontal) line * width + point else point * width + line
                    output[index] = ((a / 7) shl 24) or ((r / 7) shl 16) or ((g / 7) shl 8) or (b / 7)
                    add(color(point - 3), -1); add(color(point + 4), 1)
                }
            }
            pixels = output
        }
    }
    bitmap.setPixels(pixels, 0, width, 0, 0, width, height)
    return bitmap
}
