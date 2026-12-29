/*
 *     Pupil, Hitomi.la viewer for Android
 *     Copyright (C) 2019  tom5079
 *
 *     This program is free software: you can redistribute it and/or modify
 *     it under the terms of the GNU General Public License as published by
 *     the Free Software Foundation, either version 3 of the License, or
 *     (at your option) any later version.
 *
 *     This program is distributed in the hope that it will be useful,
 *     but WITHOUT ANY WARRANTY; without even the implied warranty of
 *     MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *     GNU General Public License for more details.
 *
 *     You should have received a copy of the GNU General Public License
 *     along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */

package app.hitomi.engine

import android.app.Activity
import android.app.Application
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import android.os.Bundle
import androidx.appcompat.app.AppCompatDelegate
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.gif.AnimatedImageDecoder
import coil3.gif.GifDecoder
import coil3.network.ktor3.KtorNetworkFetcherFactory
import com.google.android.gms.common.GooglePlayServicesNotAvailableException
import com.google.android.gms.common.GooglePlayServicesRepairableException
import com.google.android.gms.security.ProviderInstaller
import app.hitomi.R
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.request.HttpRequestPipeline
import io.ktor.http.HttpHeaders
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import okhttp3.Credentials
import okhttp3.OkHttpClient
import app.hitomi.engine.hitomi.SearchQuery
import app.hitomi.engine.hitomi.parseQueryLine
import app.hitomi.engine.services.WatchlistWorker
import app.hitomi.engine.types.Tag
import app.hitomi.engine.util.*
import java.io.File
import java.io.IOException
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI
import java.security.KeyStore
import java.security.SecureRandom
import java.security.cert.CertificateFactory
import java.util.*
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager
import kotlin.concurrent.thread

val histories = SetStore(
    fileName = "histories.json",
    elementSerializer = Int.serializer(),
    legacyFileName = "histories.json",
)
val favorites = SetStore(
    fileName = "favorites.json",
    elementSerializer = Int.serializer(),
    legacyFileName = "favorites.json",
)
val favoriteTags = SetStore(
    fileName = "favorite_tags.json",
    elementSerializer = Tag.serializer(),
    legacyFileName = "favorites_tags.json",
)
val readLater = SetStore(
    fileName = "read_later.json",
    elementSerializer = Int.serializer(),
)
val searchHistory = SetStore(
    fileName = "search_history.json",
    elementSerializer = SearchQuery.serializer(),
    legacyFileName = "search_histories.json",
    readLegacy = { text ->
        Json.decodeFromString(ListSerializer(String.serializer()), text)
            .mapNotNull(::parseQueryLine)
    },
)
val watchlist = WatchlistStore(
    fileName = "watchlist.json",
    onWatchesChanged = { WatchlistWorker.sync(HitomiEngine.instance) },
)
val searchState = GalleryListStateStore(fileName = "search_state.json")
val settings = SettingsStore(fileName = "settings.json")

private const val BROWSER_USER_AGENT =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/94.0.4606.81 Safari/537.36"

/** okhttp's own default, restored whenever the preference is cleared. */
private const val DEFAULT_MAX_REQUESTS = 64
private const val MAX_REQUESTS_PER_HOST = 16

private const val HTTP_CACHE_SIZE = 50L * 1024 * 1024

/**
 * Backs [client], and through it Coil. Private on purpose: the client makes the
 * requests, and the settings okhttp still owns are reachable as [setProxy] and
 * [setMaxConcurrentRequests].
 */
private lateinit var okHttp: OkHttpClient

/** 供 Eh 原生图片缓存及阅读器复用 Pupil 的证书、代理和连接池。 */
fun originalOkHttpClient(): OkHttpClient = okHttp

lateinit var client: HttpClient

lateinit var cachedClient: HttpClient

/**
 * okhttp bakes the proxy into the client, but the proxy preference changes at
 * runtime. Routing it through a selector keeps [client] and the hitomi client
 * derived from it on one engine instead of leaving stale copies behind on every
 * change.
 */
private object HitomiProxySelector : ProxySelector() {
    @Volatile var nativeSelector: ProxySelector? = null
    @Volatile
    var proxyInfo: ProxyInfo = ProxyInfo(Proxy.Type.DIRECT)

    override fun select(uri: URI?): List<Proxy> = nativeSelector?.select(uri) ?: listOf(proxyInfo.proxy())

    override fun connectFailed(uri: URI?, address: SocketAddress?, failure: IOException?) = Unit
}

/** 原生设置页与 Pupil/Ktor/图片请求共用一个可变代理选择器。 */
fun useNativeProxy(selector: ProxySelector) {
    HitomiProxySelector.nativeSelector = selector
    okHttp.connectionPool.evictAll()
}

fun setProxy(proxyInfo: ProxyInfo) {
    HitomiProxySelector.proxyInfo = proxyInfo
    okHttp.connectionPool.evictAll()
}

/**
 * Caps in-flight requests across [client]. Applied to the shared
 * okhttp dispatcher, so it takes effect without rebuilding anything.
 */
fun setMaxConcurrentRequests(max: Int) {
    val effective = if (max <= 0) DEFAULT_MAX_REQUESTS else max
    okHttp.dispatcher.maxRequests = effective
    okHttp.dispatcher.maxRequestsPerHost = effective.coerceAtMost(MAX_REQUESTS_PER_HOST)
}

fun createProxyAuthenticator(): okhttp3.Authenticator = okhttp3.Authenticator { route, response ->
    if (response.request.header("Proxy-Authorization") != null) return@Authenticator null
    val proxy = route?.proxy ?: return@Authenticator null
    if (proxy.type() != Proxy.Type.HTTP) return@Authenticator null
    // Only send credentials to our explicitly configured HTTP proxy (never to a system proxy).
    if (HitomiProxySelector.nativeSelector != null) {
        if (app.hitomi.Settings.getProxyType() != app.hitomi.EhProxySelector.TYPE_HTTP) return@Authenticator null
        val addr = proxy.address() as? java.net.InetSocketAddress ?: return@Authenticator null
        val configuredHost = app.hitomi.Settings.getProxyIp()
        val configuredPort = app.hitomi.Settings.getProxyPort()
        if (addr.port != configuredPort || !addr.hostString.equals(configuredHost, ignoreCase = true)) {
            return@Authenticator null
        }
    } else if (HitomiProxySelector.proxyInfo.type != Proxy.Type.HTTP) {
        return@Authenticator null
    }
    HitomiProxySelector.proxyInfo.credentials?.let { (username, password) ->
        response.request.newBuilder()
            .header("Proxy-Authorization", Credentials.basic(username, password))
            .build()
    }
}

private fun buildEngine(context: Context): OkHttpClient {
    val keyStore = keyStoreWithISRGRoot(context)
    val tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(keyStore) }
    val trustManager = tmf.trustManagers.filterIsInstance<X509TrustManager>().first()
    val sslContext = SSLContext.getInstance("TLS").apply { init(null, tmf.trustManagers, SecureRandom()) }
    return OkHttpClient.Builder()
        .sslSocketFactory(sslContext.socketFactory, trustManager)
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .proxySelector(HitomiProxySelector)
        .proxyAuthenticator(createProxyAuthenticator())
        .build()
}

private fun buildClient(okHttpEngine: OkHttpClient): HttpClient = HttpClient(OkHttp) {
    expectSuccess = false

    engine { preconfigured = okHttpEngine }

    install("HitomiDefaultHeaders") {
        requestPipeline.intercept(HttpRequestPipeline.State) {
            context.headers.apply {
                if (!contains("Referer"))
                    append("Referer", "https://hitomi.la/")

                // Only impose the browser User-Agent when the request hasn't set its
                // own. Codeberg (release feed) rejects browser-like UAs with 403,
                // so those requests supply a non-browser UA of their own.
                if (!contains(HttpHeaders.UserAgent))
                    append(HttpHeaders.UserAgent, BROWSER_USER_AGENT)
            }
        }
    }
}

fun trustManagerFor(context: Context): X509TrustManager =
    TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
        .apply { init(keyStoreWithISRGRoot(context)) }
        .trustManagers
        .filterIsInstance<X509TrustManager>()
        .first()

private fun keyStoreWithISRGRoot(context: Context): KeyStore {
    val keyStore = KeyStore.getInstance(KeyStore.getDefaultType())
    keyStore.load(null, null)

    val certificateFactory = CertificateFactory.getInstance("X.509")

    val certificate = context.resources.openRawResource(R.raw.isrgrootx1).use {
        certificateFactory.generateCertificate(it)
    }

    keyStore.setCertificateEntry("isrgrootx1", certificate)

    var certIndex = 0
    TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
        .apply { init(null as KeyStore?) }
        .trustManagers
        .filterIsInstance<X509TrustManager>()
        .forEach { trustManager ->
            trustManager.acceptedIssuers.forEach { acceptedIssuer ->
                keyStore.setCertificateEntry("sys_${certIndex++}_${acceptedIssuer.serialNumber}", acceptedIssuer)
            }
        }

    return keyStore
}

fun getSSLContext(context: Context): SSLContext {
    val trustManagerFactory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
    trustManagerFactory.init(keyStoreWithISRGRoot(context))

    val sslContext = SSLContext.getInstance("TLS")
    sslContext.init(null, trustManagerFactory.trustManagers, SecureRandom())

    return sslContext
}

open class HitomiEngine : Application(), SingletonImageLoader.Factory {
    companion object {
        lateinit var instance: HitomiEngine
            private set
    }

    /**
     * Whoever is on screen right now, so code with nothing but an application
     * context — a broadcast receiver, say — can tell whether the user is looking
     * at the app and put something in front of them instead of in the shade.
     */
    var resumedActivity: Activity? = null
        private set

    /**
     * Coil fetches over [client], which carries the Referer and User-Agent the
     * image hosts require along with the proxy and the trust store. Asked for
     * lazily, since the client is only built in [onCreate].
     */
    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components {
                add(KtorNetworkFetcherFactory(httpClient = { client }))

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) add(AnimatedImageDecoder.Factory())
                else add(GifDecoder.Factory())
            }
            .build()

    override fun onCreate() {
        instance = this

        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityResumed(activity: Activity) {
                resumedActivity = activity
            }

            override fun onActivityPaused(activity: Activity) {
                if (resumedActivity === activity) resumedActivity = null
            }

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityStarted(activity: Activity) = Unit
            override fun onActivityStopped(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })

        AppCompatDelegate.setCompatVectorFromResourcesEnabled(true)

        preferences = getSharedPreferences("${packageName}_preferences", MODE_PRIVATE)

        // Load all 8 DataStore files in parallel instead of 8 sequential main-thread blocks.
        runBlocking(Dispatchers.IO) {
            listOf(
                async { settings.initAsync(this@HitomiEngine) },
                async { histories.initAsync(this@HitomiEngine) },
                async { favorites.initAsync(this@HitomiEngine) },
                async { favoriteTags.initAsync(this@HitomiEngine) },
                async { readLater.initAsync(this@HitomiEngine) },
                async { searchHistory.initAsync(this@HitomiEngine) },
                async { watchlist.initAsync(this@HitomiEngine) },
                async { searchState.initAsync(this@HitomiEngine) },
            ).awaitAll()
        }

        DefaultQuery.init()

        val userID = Preferences["user_id", ""].let {  userID ->
            if (userID.isEmpty()) UUID.randomUUID().toString().also { Preferences["user_id"] = it }
            else userID
        }

        Crashlytics.init(this, userID)

        // Ahead of the client: the SSLContext below binds whichever security provider
        // is current, so the upgraded one has to be in place first.
        try {
            ProviderInstaller.installIfNeeded(this)
        } catch (e: GooglePlayServicesRepairableException) {
            e.printStackTrace()
        } catch (e: GooglePlayServicesNotAvailableException) {
            e.printStackTrace()
        }

        okHttp = buildEngine(this)
        setProxy(settings.value.proxy)
        setMaxConcurrentRequests(settings.value.maxConcurrentDownload)
        client = buildClient(okHttp)
        cachedClient = buildClient(
            okHttp.newBuilder()
                .cache(okhttp3.Cache(File(cacheDir, "http"), HTTP_CACHE_SIZE))
                .build()
        )
        thread { File(cacheDir, "hitomi-http").deleteRecursively() }

        WatchlistWorker.sync(this)

        favoriteTags.removeAll(favoriteTags.items.filter { it.tag.contains('_') })

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.deleteNotificationChannel("watchlist")
        }

        AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_YES)

        super.onCreate()
    }

}
