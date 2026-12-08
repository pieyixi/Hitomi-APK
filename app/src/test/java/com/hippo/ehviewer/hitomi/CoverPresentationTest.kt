package com.hippo.ehviewer.hitomi

import android.app.Application
import android.app.Activity
import android.content.Context
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.TransitionDrawable
import android.os.Parcel
import com.hippo.conaco.Conaco
import com.hippo.ehviewer.EhApplication
import com.hippo.ehviewer.client.EhCacheKeyFactory
import com.hippo.ehviewer.client.data.GalleryPreview
import com.hippo.ehviewer.client.data.LargePreviewSet
import com.hippo.lib.image.Image
import com.hippo.widget.LoadImageViewNew
import com.hippo.widget.LoadImageView
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Robolectric
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implements
import org.robolectric.annotation.Implementation

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34], application=Application::class, shadows=[CoverPresentationTest.AppShadow::class])
class CoverPresentationTest {
    @Implements(EhApplication::class)
    class AppShadow {
        companion object {
            @Implementation @JvmStatic fun getConaco(context: Context): Conaco<Image>? = null
        }
    }
    class Cover(context: Context): LoadImageViewNew(context) {
        fun detachForTest() { super.onDetachedFromWindow() }
        fun attachForTest() { super.onAttachedToWindow() }
    }
    private fun cover(): Pair<Cover, ColorDrawable> {
        val activity=Robolectric.buildActivity(Activity::class.java).setup().visible().get()
        val view=Cover(activity)
        activity.setContentView(view)
        assertTrue(view.isShown)
        val drawable=ColorDrawable(0xffcc8899.toInt())
        assertTrue(view.onGetValue(Image.decode(drawable)!!,Conaco.SOURCE_DISK))
        return view to (view.drawable as ColorDrawable)
    }
    @Test fun `disk cover is fully visible immediately without a second fade`() {
        val (view,drawable)=cover()
        assertSame(drawable,view.drawable)
        assertFalse(view.drawable is TransitionDrawable)
        assertEquals(255,view.drawable.alpha)
    }
    @Test fun `binding the same loaded cover preserves the existing drawable without a new request`() {
        val (view,drawable)=cover()
        for ((name,value) in listOf("mKey" to "cover", "mUrl" to "https://test.invalid/cover")) {
            LoadImageViewNew::class.java.getDeclaredField(name).apply { isAccessible=true }.set(view,value)
        }
        repeat(5) { view.load("cover","https://test.invalid/cover",false) }
        assertSame(drawable,view.drawable)
        assertEquals(255,view.drawable.alpha)
    }
    @Test fun `temporary window detach and reattach preserve the held cover`() {
        val (view,drawable)=cover()
        view.detachForTest()
        assertSame(drawable,view.drawable)
        view.attachForTest()
        assertSame(drawable,view.drawable)
        assertEquals(255,view.drawable.alpha)
    }

    class LegacyCover(context: Context): LoadImageView(context) {
        fun detachForTest() { super.onDetachedFromWindow() }
        fun attachForTest() { super.onAttachedToWindow() }
    }
    private fun legacyCover(): Pair<LegacyCover, ColorDrawable> {
        val activity=Robolectric.buildActivity(Activity::class.java).setup().visible().get()
        val view=LegacyCover(activity);activity.setContentView(view)
        assertTrue(view.isShown)
        assertTrue(view.onGetValue(Image.decode(ColorDrawable(0xffcc8899.toInt()))!!,Conaco.SOURCE_DISK))
        return view to (view.drawable as ColorDrawable)
    }
    @Test fun `history favorites and downloads disk covers appear without a second fade`() {
        val (view,drawable)=legacyCover()
        assertFalse(view.drawable is TransitionDrawable)
        assertEquals(255,drawable.alpha)
    }
    @Test fun `history favorites and downloads keep their held image across a temporary detach`() {
        val (view,drawable)=legacyCover()
        view.detachForTest();assertSame(drawable,view.drawable)
        view.attachForTest();assertSame(drawable,view.drawable)
    }
    @Test fun `legacy cover metadata rebind does not reload the unchanged image`() {
        val (view,drawable)=legacyCover()
        for ((name,value) in listOf("mKey" to "cover", "mUrl" to "https://test.invalid/cover")) {
            LoadImageView::class.java.getDeclaredField(name).apply { isAccessible=true }.set(view,value)
        }
        repeat(5) { view.load("cover","https://test.invalid/cover",false) }
        assertSame(drawable,view.drawable)
    }
    @Test fun `a restored preview row can load using its reconstructed cache key`() {
        val set = LargePreviewSet()
        val url = "https://test.invalid/preview.webp"
        set.addItem(7, url, "https://test.invalid/page")
        val parcel = Parcel.obtain()
        val restored = try {
            set.getGalleryPreview(42, 0).writeToParcel(parcel, 0)
            parcel.setDataPosition(0)
            GalleryPreview.CREATOR.createFromParcel(parcel)
        } finally {
            parcel.recycle()
        }
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val target = object : LoadImageView(activity) {
            var request: Pair<String?, String?>? = null

            override fun load(key: String?, url: String?) {
                request = key to url
            }
        }
        restored.load(target, 42)
        assertEquals(EhCacheKeyFactory.getLargePreviewKey(42, 7) to url, target.request)
    }

    @Test fun `two views using the same cached image have independent drawable state`() {
        val (first,_)=cover();val (second,_)=cover()
        val image=Image.decode(ColorDrawable(0xffcc8899.toInt()))!!
        first.onGetValue(image,Conaco.SOURCE_MEMORY);second.onGetValue(image,Conaco.SOURCE_MEMORY)
        assertNotSame(first.drawable,second.drawable)
        first.drawable.alpha=30
        assertEquals(255,second.drawable.alpha)
    }
}
