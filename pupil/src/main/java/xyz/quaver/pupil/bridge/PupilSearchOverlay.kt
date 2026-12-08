package xyz.quaver.pupil.bridge

import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.graphicsLayer
import android.content.Context
import android.content.res.Configuration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.layout
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import android.view.View
import android.graphics.drawable.Drawable
import android.widget.ImageView
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.systemBars
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.graphics.Insets
import androidx.compose.runtime.*
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.painterResource
import kotlinx.serialization.json.Json
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.first
import androidx.compose.ui.platform.LocalFocusManager
import xyz.quaver.pupil.hitomi.SearchQuery
import xyz.quaver.pupil.searchState
import xyz.quaver.pupil.ui.compose.*

/** Eh 提供列表和导航，搜索区域直接使用 Pupil 原来的完整搜索栏。 */
@OptIn(ExperimentalLayoutApi::class)
class PupilSearchOverlay(context: Context, private val viewId: Int, private val menuDrawable: Drawable, private val darkTheme: Boolean, private val callbacks: Callbacks) {
    interface Callbacks {
        fun onQueryChanged(serialized: String?)
        fun onSortChanged()
        fun onOpenGallery(id: Int)
        fun onSearchExpandedChange(expanded: Boolean)
        fun onOpenMenu()
    }
    private var query by mutableStateOf<SearchQuery?>(null)
    private var state by mutableStateOf(HitomiSearchBarState.NORMAL)
    private val imeLifecycle = SearchImeLifecycle()
    private var offset by mutableIntStateOf(0)
    private var screenCovered by mutableStateOf(false)
    private var backdrop by mutableStateOf<android.graphics.Bitmap?>(null)
    private var backRequests by mutableIntStateOf(0)
    fun requestBack() { if (hasBackHandling()) backRequests++ }
    private var backdropGeneration = 0
    private var backdropRequest: BackdropRequest? = null
    private var backdropVisible by mutableStateOf(false)
    private fun dataSettingsKey() = "${PupilData.defaultQuerySignature()}|${PupilData.perPage()}"
    private var appliedDataSettings = dataSettingsKey()
    fun hasBackHandling() = !screenCovered && state != HitomiSearchBarState.NORMAL
    fun setCovered(value: Boolean) {
        screenCovered = value
        imeLifecycle.setInputExpected(!value && (state == HitomiSearchBarState.SEARCH || state == HitomiSearchBarState.FILTERS))
        callbacks.onSearchExpandedChange(!value && state != HitomiSearchBarState.NORMAL)
        if (value) imeLifecycle.detach() else if (view.isAttachedToWindow) imeLifecycle.attach(view, viewId)
        if (value) {
            backdropGeneration++; backdropRequest?.cancel(); backdropRequest = null
            backdropVisible = false; backdrop = null
        }
    }
    private fun invalidateBackdrop() {
        backdropGeneration++; backdropRequest?.cancel(); backdropRequest = null
        backdropVisible = false; backdrop = null
    }
    private fun setPanelState(target: HitomiSearchBarState) {
        imeLifecycle.setInputExpected(!screenCovered && (target == HitomiSearchBarState.SEARCH || target == HitomiSearchBarState.FILTERS))
        callbacks.onSearchExpandedChange(!screenCovered && target != HitomiSearchBarState.NORMAL)
        if (target != HitomiSearchBarState.NORMAL && state == HitomiSearchBarState.NORMAL && !screenCovered) {
            val generation = ++backdropGeneration
            backdropRequest?.cancel()
            backdropRequest = captureSearchBackdrop(view) { bitmap ->
                if (generation == backdropGeneration && state != HitomiSearchBarState.NORMAL && !screenCovered) {
                    backdrop = bitmap; backdropVisible = bitmap != null
                } else bitmap?.recycle()
            }
        } else if (target == HitomiSearchBarState.NORMAL) {
            backdropGeneration++; backdropRequest?.cancel(); backdropRequest = null
            backdropVisible = false
        }
        state = target
    }
    fun setQuery(value: String?) {
        query = value?.let { Json.decodeFromString<SearchQuery>(it) }
        // 原生书签同时恢复筛选、每页数量与页码；不把这次恢复当成新筛选。
        appliedDataSettings = dataSettingsKey()
    }
    fun setTopOffset(value: Int) {
        // 搜索编辑时不跟随底层列表刷新产生的滚动位移，避免语言菜单跳到别处。
        if (state == HitomiSearchBarState.NORMAL) offset = value
    }
    fun showFilters() { setPanelState(HitomiSearchBarState.FILTERS); offset = 0 }
    val view: View = ComposeView(context).apply {
        id = viewId
        addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = imeLifecycle.attach(v, viewId)
            override fun onViewDetachedFromWindow(v: View) { imeLifecycle.detach(); backdropGeneration++; backdropRequest?.cancel() }
        })
        // 该容器不跨系统栏。把实际分发给 Compose 的系统栏改为零，既避免
        // padding 重复，也让原组件计算展开高度时不会再次扣掉状态栏。
        ViewCompat.setOnApplyWindowInsetsListener(this) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            WindowInsetsCompat.Builder(insets)
                .setInsets(WindowInsetsCompat.Type.systemBars(), Insets.NONE)
                .setInsetsIgnoringVisibility(WindowInsetsCompat.Type.systemBars(), Insets.NONE)
                .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(ime.left, ime.top, ime.right, (ime.bottom - bars.bottom).coerceAtLeast(0)))
                .build()
        }
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
        setContent {
            val searchContext = remember(context, darkTheme) {
                android.view.ContextThemeWrapper(context, 0).apply {
                    applyOverrideConfiguration(Configuration(context.resources.configuration).apply {
                        uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
                            if (darkTheme) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
                    })
                }
            }
            CompositionLocalProvider(LocalContext provides searchContext, LocalConfiguration provides searchContext.resources.configuration) {
            PupilTheme(useDarkTheme = darkTheme) {
              CompositionLocalProvider(LocalScreenCovered provides screenCovered, LocalContentColor provides MaterialTheme.colorScheme.onSurface, LocalSearchImeLifecycle provides imeLifecycle) {
                val dataSettings = dataSettingsKey()
                LaunchedEffect(dataSettings, screenCovered, state) {
                    // 默认筛选在关闭编辑器后刷新列表，菜单打开期间不重建底层布局。
                    if (!screenCovered && state == HitomiSearchBarState.NORMAL && dataSettings != appliedDataSettings) {
                        appliedDataSettings = dataSettings
                        PupilData.invalidate()
                        callbacks.onSortChanged()
                    }
                }
                // 原组件用窗口总高减去状态栏计算展开高度；Eh 容器已减过一次。
                // 补足测量坐标，再消费 padding，保持原组件的实际可见边界。
                // 键盘出现时，imePadding 已按可用高度约束面板，不再补偿状态栏。
                val statusHeight = if (WindowInsets.isImeVisible) 0 else WindowInsets.statusBars.getTop(LocalDensity.current)
                Box(Modifier.fillMaxSize().layout { measurable, constraints ->
                    val child = measurable.measure(constraints.copy(minHeight = constraints.minHeight + statusHeight, maxHeight = constraints.maxHeight + statusHeight))
                    layout(constraints.maxWidth, constraints.maxHeight) { child.place(0, 0) }
                }.consumeWindowInsets(WindowInsets.systemBars)) {
                val backdropAlpha = animateFloatAsState(if (backdropVisible && !screenCovered) 1f else 0f, tween(180), label = "searchBackdrop")
                LaunchedEffect(backdropVisible, screenCovered) {
                    if (!backdropVisible || screenCovered) {
                        snapshotFlow { backdropAlpha.value }.first { it <= .001f }
                        if (!backdropVisible || screenCovered) backdrop = null
                    }
                }
                backdrop?.let { bitmap ->
                    androidx.compose.foundation.Image(
                        bitmap = bitmap.asImageBitmap(),
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize().graphicsLayer { alpha = backdropAlpha.value },
                        contentScale = androidx.compose.ui.layout.ContentScale.FillBounds,
                        filterQuality = androidx.compose.ui.graphics.FilterQuality.Medium,
                    )
                }
                HitomiSearchBar(
                    query = query,
                    onQueryChange = { selected ->
                        if (query != selected) invalidateBackdrop()
                        query = selected
                        val serialized = selected?.let { Json.encodeToString(SearchQuery.serializer(), it) }
                        searchState.set(searchState.state.copy(query = selected))
                        callbacks.onQueryChanged(serialized)
                    },
                    topOffset = offset,
                    onTopOffsetChange = { offset = it },
                    state = state,
                    backRequest = backRequests,
                    onStateChange = ::setPanelState,
                    onOpenGallery = callbacks::onOpenGallery,
                    onExpandedChange = { expanded ->
                        callbacks.onSearchExpandedChange(expanded)
                    },
                    navigationIcon = {
                        IconButton(onClick = callbacks::onOpenMenu) {
                            AndroidView(factory = { ImageView(it).apply { setImageDrawable(menuDrawable); contentDescription = "打开侧边栏" } }, modifier = Modifier.size(24.dp))
                        }
                    },
                    actions = {
                        SortModeMenu(sortMode = searchState.state.sortMode, onSortModeChange = { sort ->
                            searchState.set(searchState.state.copy(sortMode = sort, page = 1))
                            invalidateBackdrop()
                            if (!sort.isDate) PupilData.invalidate()
                            callbacks.onSortChanged()
                        })
                    },
                    content = {},
                )
                }
              }
            }
            }
        }
    }
}
