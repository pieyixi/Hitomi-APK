package xyz.quaver.pupil.bridge

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.setContent
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import kotlinx.serialization.json.Json
import xyz.quaver.pupil.hitomi.SearchQuery
import xyz.quaver.pupil.searchState
import xyz.quaver.pupil.ui.compose.HitomiSearchBar
import xyz.quaver.pupil.ui.compose.HitomiSearchBarState
import xyz.quaver.pupil.ui.compose.PupilTheme
import xyz.quaver.pupil.ui.compose.SortModeMenu

/** 只承载 Pupil 原组件，不重写搜索编辑器、样式或搜索状态机。 */
class PupilSearchActivity : ComponentActivity() {
    override fun attachBaseContext(base: android.content.Context) {
        val language = base.getSharedPreferences("${base.packageName}_preferences", MODE_PRIVATE).getString("app_language", "zh-CN")
        val config = android.content.res.Configuration(base.resources.configuration).apply {
            uiMode = (uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK.inv()) or android.content.res.Configuration.UI_MODE_NIGHT_YES
            if (!language.isNullOrEmpty() && language != "system") setLocale(java.util.Locale.forLanguageTag(language))
        }
        super.attachBaseContext(base.createConfigurationContext(config))
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(statusBarStyle = androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = androidx.activity.SystemBarStyle.dark(android.graphics.Color.rgb(37, 37, 37)))
        super.onCreate(savedInstanceState)
        val initial = if (intent.hasExtra(EXTRA_QUERY)) intent.getStringExtra(EXTRA_QUERY)?.let {
            runCatching { Json.decodeFromString<SearchQuery>(it) }.getOrNull()
        } else searchState.state.query
        setContent {
            PupilTheme(useDarkTheme = intent.getBooleanExtra("hitomi_dark", resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK == android.content.res.Configuration.UI_MODE_NIGHT_YES)) {
              CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides androidx.compose.material3.MaterialTheme.colorScheme.onSurface) {
                var query by remember { mutableStateOf(initial) }
                var state by rememberSaveable { mutableStateOf(if (intent.getBooleanExtra(EXTRA_FILTERS, false)) HitomiSearchBarState.FILTERS else HitomiSearchBarState.SEARCH) }
                var offset by remember { mutableIntStateOf(0) }
                var sort by remember { mutableStateOf(searchState.state.sortMode) }
                HitomiSearchBar(
                    query = query,
                    onQueryChange = { selected ->
                        query = selected
                        if (state == HitomiSearchBarState.NORMAL) {
                            searchState.set(searchState.state.copy(query = selected, sortMode = sort, page = 1))
                            val value = selected?.let { Json.encodeToString(SearchQuery.serializer(), it) }
                            setResult(Activity.RESULT_OK, Intent().putExtra(EXTRA_QUERY, value).putExtra("query_label", selected?.toString().orEmpty()))
                            finish()
                        }
                    },
                    topOffset = offset,
                    onTopOffsetChange = { offset = it },
                    state = state,
                    onStateChange = { state = it; if ((it == HitomiSearchBarState.NORMAL || it == HitomiSearchBarState.SEARCH) && intent.getBooleanExtra(EXTRA_FILTERS, false)) finish() },
                    onOpenGallery = { galleryID ->
                        setResult(Activity.RESULT_OK, Intent().putExtra("gallery_id", galleryID)); finish()
                    },
                    actions = { SortModeMenu(sortMode = sort, onSortModeChange = { sort = it }) },
                    content = { Box(Modifier.fillMaxSize()) },
                )
              }
            }
        }
    }
    override fun onResume() {
        super.onResume()
        val secure = getSharedPreferences("${packageName}_preferences", MODE_PRIVATE).getBoolean("enable_secure", false)
        if (secure) window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        else window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
    }
    companion object {
        const val EXTRA_QUERY = "pupil_query_json"
        const val EXTRA_FILTERS = "pupil_default_filters"
    }
}
