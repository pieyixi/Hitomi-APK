package com.hippo.ehviewer.hitomi

import android.app.Application
import android.graphics.Bitmap
import org.junit.Assert.assertArrayEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class BackdropBlurTest {
    @Test fun `sliding blur preserves the original clamped three pass pixel result`() {
        val w = 9; val h = 7
        var expected = IntArray(w * h) { i -> (0xff shl 24) or (((i * 17) % 256) shl 16) or (((i * 29) % 256) shl 8) or ((i * 41) % 256) }
        val image = Bitmap.createBitmap(expected, w, h, Bitmap.Config.ARGB_8888).copy(Bitmap.Config.ARGB_8888, true)
        repeat(3) {
            for (horizontal in listOf(true, false)) {
                val source = expected
                expected = IntArray(source.size) { i ->
                    val x = i % w; val y = i / w
                    var a = 0; var r = 0; var g = 0; var b = 0
                    for (d in -3..3) {
                        val sx = if (horizontal) (x + d).coerceIn(0, w - 1) else x
                        val sy = if (horizontal) y else (y + d).coerceIn(0, h - 1)
                        val c = source[sy * w + sx]
                        a += c ushr 24; r += c ushr 16 and 255; g += c ushr 8 and 255; b += c and 255
                    }
                    ((a / 7) shl 24) or ((r / 7) shl 16) or ((g / 7) shl 8) or (b / 7)
                }
            }
        }
        val requestClass = Class.forName("xyz.quaver.pupil.bridge.BackdropRequest")
        val method = Class.forName("xyz.quaver.pupil.bridge.SearchBackdropKt").getDeclaredMethod("blurBackdrop", Bitmap::class.java, requestClass).apply { isAccessible = true }
        val result = method.invoke(null, image, requestClass.getDeclaredConstructor().newInstance()) as Bitmap
        val actual = IntArray(w * h); result.getPixels(actual, 0, w, 0, 0, w, h)
        assertArrayEquals(expected, actual)
    }
}
