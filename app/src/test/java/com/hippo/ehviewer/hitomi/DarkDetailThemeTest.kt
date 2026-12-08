package com.hippo.ehviewer.hitomi

import android.app.Activity
import android.app.Application
import android.util.Xml
import androidx.appcompat.widget.AppCompatTextView
import org.xmlpull.v1.XmlPullParser
import org.junit.Assert.assertTrue
import android.widget.TextView
import com.hippo.ehviewer.R
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class DarkDetailThemeTest {
    @Test fun `detail header inflates under fixed dark theme`() {
        val activity = Robolectric.buildActivity(Activity::class.java).get()
        activity.setTheme(R.style.AppTheme_Main_Dark)
        // 直接加载导致真机崩溃的实际 XML 节点，避免整个头部触发图片加载服务。
        activity.resources.getLayout(R.layout.gallery_detail_header).use { xml ->
            var found = false
            while (xml.next() != XmlPullParser.END_DOCUMENT) {
                if (xml.eventType == XmlPullParser.START_TAG &&
                    xml.getAttributeResourceValue("http://schemas.android.com/apk/res/android", "id", 0) == R.id.new_version) {
                    assertNotNull(AppCompatTextView(activity, Xml.asAttributeSet(xml)).textColors)
                    found = true
                    break
                }
            }
            assertTrue(found)
        }
    }
}
