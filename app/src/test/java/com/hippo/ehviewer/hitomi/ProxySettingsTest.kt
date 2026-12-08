package com.hippo.ehviewer.hitomi

import android.app.Application
import com.hippo.ehviewer.EhProxySelector
import com.hippo.ehviewer.Settings
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.net.*
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ProxySettingsTest {
    @Test fun `the shared selector follows live HTTP SOCKS direct and system choices`() {
        Settings.initialize(RuntimeEnvironment.getApplication())
        val previous = ProxySelector.getDefault()
        val system = Proxy(Proxy.Type.HTTP, InetSocketAddress("127.0.0.1", 18081))
        try {
            ProxySelector.setDefault(object : ProxySelector() {
                override fun select(uri: URI?) = listOf(system)
                override fun connectFailed(uri: URI?, sa: SocketAddress?, ioe: IOException?) = Unit
            })
            val selector = EhProxySelector::class.java.getDeclaredConstructor().apply { isAccessible = true }.newInstance()
            val uri = URI("https://example.test/")
            Settings.putProxyIp("127.0.0.1"); Settings.putProxyPort(18082)
            for ((type, expected) in listOf(2 to Proxy.Type.HTTP, 3 to Proxy.Type.SOCKS, 0 to Proxy.Type.DIRECT)) {
                Settings.putProxyType(type); selector.updateProxy()
                assertEquals(expected, selector.select(uri).single().type())
            }
            Settings.putProxyType(1); selector.updateProxy()
            assertEquals(listOf(system), selector.select(uri))
        } finally { ProxySelector.setDefault(previous) }
    }
}
