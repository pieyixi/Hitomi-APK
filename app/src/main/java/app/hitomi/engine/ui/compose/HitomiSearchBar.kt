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

package app.hitomi.engine.ui.compose

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateDp
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateTo
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imeAnimationTarget
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Label
import androidx.compose.material.icons.filled.Book
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.Female
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Male
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarOutline
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.layout
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.foundation.layout.ime
import app.hitomi.engine.bridge.LocalSearchImeLifecycle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import kotlinx.coroutines.delay
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import app.hitomi.R
import app.hitomi.engine.favoriteTags
import app.hitomi.engine.hitomi.SearchQuery
import app.hitomi.engine.hitomi.toQueryText
import app.hitomi.engine.searchHistory
import app.hitomi.engine.settings
import app.hitomi.engine.types.Tag
import app.hitomi.engine.util.DefaultQuery
import app.hitomi.engine.util.translations
import app.hitomi.engine.util.wordCapitalize

/** What the expanded search bar is editing, whichever editor is on screen. */
sealed interface SearchEditorController {
    /** The query the bar hands back when it collapses, text still being typed included. */
    fun commitQuery(): SearchQuery?

    val isEmpty: Boolean

    fun clear()

    fun replaceWith(query: SearchQuery?)
}

enum class HitomiSearchBarState {
    NORMAL,
    SEARCH,

    FILTERS,
    HISTORY,
}

private val iconMap: Map<String, ImageVector> = mapOf(
    "female" to Icons.Default.Female,
    "male" to Icons.Default.Male,
    "artist" to Icons.Default.Brush,
    "group" to Icons.Default.Group,
    "character" to Icons.Default.Face,
    "series" to Icons.Default.Book,
    "type" to Icons.Default.Folder,
    "language" to Icons.Default.Translate,
    "tag" to Icons.AutoMirrored.Filled.Label,
)

object TagColors {
    val Female = Color(0xFFD81B60)
    val Male = Color(0xFF1976D2)
    val Favorite = Color(0xFFFF9800)
    val ReadLater = Color(0xFF00897B)
}

/** Hitomi's language names to the flag that stands in for the Translate icon. */
private val languageIconMap: Map<String, Int> = mapOf(
    "albanian" to R.drawable.language_albanian,
    "catalan" to R.drawable.language_catalan,
    "cebuano" to R.drawable.language_philippines,
    "chinese" to R.drawable.language_chinese,
    "czech" to R.drawable.language_czech,
    "danish" to R.drawable.language_danish,
    "dutch" to R.drawable.language_dutch,
    "english" to R.drawable.language_english,
    "estonian" to R.drawable.language_estonian,
    "finnish" to R.drawable.language_finnish,
    "french" to R.drawable.language_french,
    "german" to R.drawable.language_german,
    "greek" to R.drawable.language_greek,
    "hebrew" to R.drawable.language_hebrew,
    "hungarian" to R.drawable.language_hungarian,
    "indonesian" to R.drawable.language_indonesian,
    "italian" to R.drawable.language_italian,
    "japanese" to R.drawable.language_japanese,
    "javanese" to R.drawable.language_javanese,
    "korean" to R.drawable.language_korean,
    "latin" to R.drawable.language_latin,
    "mongolian" to R.drawable.language_mongolian,
    "norwegian" to R.drawable.language_norwegian,
    "persian" to R.drawable.language_persian,
    "polish" to R.drawable.language_polish,
    "portuguese" to R.drawable.language_portuguese,
    "romanian" to R.drawable.language_romanian,
    "russian" to R.drawable.language_russian,
    "slovak" to R.drawable.language_slovak,
    "spanish" to R.drawable.language_spanish,
    "swedish" to R.drawable.language_swedish,
    "tagalog" to R.drawable.language_philippines,
    "thai" to R.drawable.language_thai,
    "turkish" to R.drawable.language_turkish,
    "ukrainian" to R.drawable.language_ukrainian,
    "vietnamese" to R.drawable.language_vietnamese,
)

@Composable
fun languageIcon(language: String): Int? = languageIconMap[language]

@Composable
fun tagLabel(area: String, tag: String): String {
    val languageNames = rememberLanguageNames()

    return if (area == "language") languageNames[tag] ?: tag
    else (translations[tag] ?: tag).wordCapitalize()
}

@Composable
fun TagChipIcon(area: String, tag: String = "") {
    val flag = if (area == "language") languageIconMap[tag] else null

    val icon = iconMap[area]

    when {
        flag != null -> Icon(
            painterResource(flag),
            contentDescription = null,
            modifier = Modifier
                .padding(4.dp)
                .size(24.dp),
            // Flags carry their own colours.
            tint = Color.Unspecified,
        )

        icon != null -> Icon(
            icon,
            contentDescription = null,
            modifier = Modifier
                .padding(4.dp)
                .size(24.dp),
        )

        else -> Spacer(Modifier.width(16.dp))
    }
}

/**
 * [TagChip] that paints itself as a favourite and toggles it from a trailing
 * star, and offers the tag to [TagBanMenu] on a long press. Drop the star with
 * [showFavoriteToggle] where the chip is only there to be picked.
 */
@Composable
fun FavoritableTagChip(
    tag: String,
    enabled: Boolean = true,
    showFavoriteToggle: Boolean = true,
    onClick: (String) -> Unit = { },
    content: @Composable (String, String) -> Unit = { area, tagPart -> Text(tagLabel(area, tagPart)) },
) {
    val parsed = remember(tag) { Tag.parseNamespaced(tag) }
    val isFavorite = favoriteTags.contains(parsed)

    var banMenuExpanded by remember(tag) { mutableStateOf(false) }

    Box {
        TagChip(
            tag = tag,
            isFavorite = isFavorite,
            enabled = enabled,
            onClick = onClick,
            onLongClick = { banMenuExpanded = true },
            content = content,
            rightIcon = { _, _ ->
                if (showFavoriteToggle) Icon(
                    imageVector = if (isFavorite) Icons.Default.Star else Icons.Default.StarOutline,
                    contentDescription = stringResource(
                        if (isFavorite) R.string.tag_remove_favorite else R.string.tag_add_favorite,
                    ),
                    modifier = Modifier
                        .padding(start = 4.dp, end = 8.dp)
                        .size(20.dp)
                        .clickable { favoriteTags.toggle(parsed) },
                )
                else Spacer(Modifier.width(16.dp))
            },
        )

        TagBanMenu(
            tag = SearchQuery.Tag(parsed.area, parsed.tag),
            expanded = banMenuExpanded,
            onDismissRequest = { banMenuExpanded = false },
        )
    }
}

/**
 * A full-width row in a list of things to pick from, where a chip would only
 * hug its own label.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SuggestionRow(
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    icon: @Composable () -> Unit,
    trailing: @Composable () -> Unit = { Spacer(Modifier.width(8.dp)) },
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(LocalTextStyle provides MaterialTheme.typography.bodyMedium) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .combinedClickable(onClick = onClick, onLongClick = onLongClick)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            icon()

            Box(Modifier.weight(1f).padding(horizontal = 4.dp)) { content() }

            trailing()
        }
    }
}

/**
 * [FavoritableTagChip] as a [SuggestionRow]: the namespace icon, the label, and
 * a star that puts the tag on or off the favourites.
 */
@Composable
fun TagSuggestionRow(
    tag: String,
    onClick: () -> Unit = { },
    showFavoriteToggle: Boolean = true,
    content: @Composable (String, String) -> Unit = { area, tagPart ->
        Text(tagLabel(area, tagPart), maxLines = 1, overflow = TextOverflow.Ellipsis)
    },
) {
    val parsed = remember(tag) { Tag.parseNamespaced(tag) }
    val isFavorite = showFavoriteToggle && favoriteTags.contains(parsed)

    var banMenuExpanded by remember(tag) { mutableStateOf(false) }

    val (area, tagPart) = tag.split(':', limit = 2).let {
        if (it.size == 1 || it[0] !in iconMap.keys) listOf("", tag) else it
    }

    Box {
        SuggestionRow(
            onClick = onClick,
            onLongClick = { banMenuExpanded = true },
            icon = {
                CompositionLocalProvider(
                    LocalContentColor provides when (area) {
                        "male" -> TagColors.Male
                        "female" -> TagColors.Female
                        else -> LocalContentColor.current
                    },
                ) {
                    TagChipIcon(area, tagPart)
                }
            },
            trailing = {
                if (showFavoriteToggle) Icon(
                    imageVector = if (isFavorite) Icons.Default.Star else Icons.Default.StarOutline,
                    contentDescription = stringResource(
                        if (isFavorite) R.string.tag_remove_favorite else R.string.tag_add_favorite,
                    ),
                    tint = if (isFavorite) TagColors.Favorite else LocalContentColor.current,
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable { favoriteTags.toggle(parsed) }
                        .padding(8.dp)
                        .size(20.dp),
                )
            },
            content = { content(area, tagPart) },
        )

        TagBanMenu(
            tag = SearchQuery.Tag(parsed.area, parsed.tag),
            expanded = banMenuExpanded,
            onDismissRequest = { banMenuExpanded = false },
        )
    }
}

/** [FavoriteArtistsChip] as a [SuggestionRow]. */
@Composable
fun FavoriteArtistsSuggestionRow(onClick: () -> Unit) {
    SuggestionRow(
        onClick = onClick,
        icon = {
            Icon(
                imageVector = Icons.Default.Star,
                contentDescription = null,
                tint = TagColors.Favorite,
                modifier = Modifier
                    .padding(4.dp)
                    .size(24.dp),
            )
        },
        content = { Text(stringResource(R.string.search_favorite_artists)) },
    )
}

/** [ReadLaterChip] as a [SuggestionRow]. */
@Composable
fun ReadLaterSuggestionRow(onClick: () -> Unit) {
    SuggestionRow(
        onClick = onClick,
        icon = {
            Icon(
                imageVector = Icons.Default.Bookmark,
                contentDescription = null,
                tint = TagColors.ReadLater,
                modifier = Modifier
                    .padding(4.dp)
                    .size(24.dp),
            )
        },
        content = { Text(stringResource(R.string.search_read_later)) },
    )
}

/** Puts a tag on, or takes it off, [DefaultQuery]'s ban list. */
@Composable
private fun TagBanMenu(
    tag: SearchQuery.Tag,
    expanded: Boolean,
    onDismissRequest: () -> Unit,
) {
    val isBanned = DefaultQuery.isBanned(tag)

    val label = tagLabel(tag.namespace.orEmpty(), tag.tag)

    DropdownMenu(expanded = expanded, onDismissRequest = onDismissRequest) {
        DropdownMenuItem(
            text = {
                Text(
                    text = stringResource(
                        if (isBanned) R.string.tag_unban else R.string.tag_ban,
                        label,
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            onClick = {
                onDismissRequest()

                if (isBanned) DefaultQuery.unban(tag) else DefaultQuery.ban(tag)
            },
            leadingIcon = {
                Icon(
                    imageVector = if (isBanned)
                        Icons.Default.Visibility
                    else
                        Icons.Default.VisibilityOff,
                    contentDescription = null,
                )
            },
        )
    }
}

/** Chip standing for [SearchQuery.FavoriteArtists]. */
@Composable
fun FavoriteArtistsChip(
    onClick: (() -> Unit)? = null,
    rightIcon: @Composable (String, String) -> Unit = { _, _ -> Spacer(Modifier.width(16.dp)) },
) {
    TagChip(
        tag = stringResource(R.string.search_favorite_artists),
        isFavorite = true,
        enabled = onClick != null,
        onClick = { onClick?.invoke() },
        leftIcon = { _, _ ->
            Icon(
                imageVector = Icons.Default.Star,
                contentDescription = null,
                modifier = Modifier
                    .padding(4.dp)
                    .size(24.dp),
            )
        },
        rightIcon = rightIcon,
        content = { _, label -> Text(label) },
    )
}

/** Chip standing for [SearchQuery.ReadLater]. */
@Composable
fun ReadLaterChip(
    onClick: (() -> Unit)? = null,
    rightIcon: @Composable (String, String) -> Unit = { _, _ -> Spacer(Modifier.width(16.dp)) },
) {
    TagChip(
        tag = stringResource(R.string.search_read_later),
        containerColor = TagColors.ReadLater,
        enabled = onClick != null,
        onClick = { onClick?.invoke() },
        leftIcon = { _, _ ->
            Icon(
                imageVector = Icons.Default.Bookmark,
                contentDescription = null,
                modifier = Modifier
                    .padding(4.dp)
                    .size(24.dp),
            )
        },
        rightIcon = rightIcon,
        content = { _, label -> Text(label) },
    )
}

/**
 * Namespace-coloured chip: male is blue, female is pink, a favourited tag is
 * orange, everything else takes the surface colour.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TagChip(
    tag: String,
    isFavorite: Boolean = false,
    containerColor: Color? = null,
    enabled: Boolean = true,
    onClick: (String) -> Unit = { },
    onLongClick: (() -> Unit)? = null,
    leftIcon: @Composable (String, String) -> Unit = { area, tagPart -> TagChipIcon(area, tagPart) },
    rightIcon: @Composable (String, String) -> Unit = { _, _ -> Spacer(Modifier.width(16.dp)) },
    content: @Composable (String, String) -> Unit = { area, tagPart -> Text(tagLabel(area, tagPart)) },
) {
    val (area, tagPart) = tag.split(':', limit = 2).let {
        if (it.size == 1 || it[0] !in iconMap.keys) listOf("", tag) else it
    }

    val surfaceColor = containerColor ?: if (isFavorite) TagColors.Favorite else when (area) {
        "male" -> TagColors.Male
        "female" -> TagColors.Female
        else -> MaterialTheme.colorScheme.surfaceVariant
    }

    val contentColor =
        if (surfaceColor == MaterialTheme.colorScheme.surfaceVariant)
            MaterialTheme.colorScheme.onSurfaceVariant
        else
            Color.White

    Surface(
        modifier = Modifier.height(32.dp),
        shape = RoundedCornerShape(16.dp),
        color = surfaceColor,
        shadowElevation = 8.dp,
    ) {
        CompositionLocalProvider(
            LocalContentColor provides contentColor,
            LocalTextStyle provides MaterialTheme.typography.bodyMedium,
        ) {
            Row(
                // Inside the Surface, so the ripple takes the chip's shape
                // instead of spilling out of the corners.
                modifier = if (enabled)
                    Modifier.combinedClickable(
                        onClick = { onClick(tag) },
                        onLongClick = onLongClick,
                    )
                else
                    Modifier,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                leftIcon(area, tagPart)
                content(area, tagPart)
                rightIcon(area, tagPart)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TagGroup(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    FlowRow(
        modifier = modifier.padding(8.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        content = { content() },
    )
}

/** Collapsed state: the active query as a horizontally scrolling chip row. */
@Composable
private fun Normal(
    query: SearchQuery?,
    simplified: Boolean,
    actions: @Composable RowScope.() -> Unit,
    navigationIcon: (@Composable () -> Unit)?,
) {
    Row(
        modifier = Modifier.height(48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        navigationIcon?.invoke()
        Row(
            modifier = Modifier
                .weight(1f)
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (navigationIcon == null) Spacer(Modifier.width(8.dp))

            when (val text = query?.toQueryText().takeIf { simplified }) {
                null -> QueryView(query)
                else -> Text(text, style = MaterialTheme.typography.titleMedium)
            }

            Spacer(Modifier.width(8.dp))
        }

        Row(content = actions)
    }
}

/** Read-only render of the query tree, used by the collapsed bar. */
@Composable
fun QueryView(query: SearchQuery?, topLevel: Boolean = true) {
    val borderModifier = if (topLevel) Modifier else Modifier.border(
        width = 0.5.dp,
        color = LocalContentColor.current,
        shape = RoundedCornerShape(8.dp),
    )

    when (query) {
        null -> Text(
            stringResource(R.string.search_hint),
            style = MaterialTheme.typography.titleMedium,
        )

        is SearchQuery.Tag -> TagChip(query.toString(), enabled = false, leftIcon = { area, part ->
            if (area == "female" || area == "male") Spacer(Modifier.width(10.dp))
            else TagChipIcon(area, part)
        })

        is SearchQuery.FavoriteArtists -> FavoriteArtistsChip()

        is SearchQuery.ReadLater -> ReadLaterChip()

        is SearchQuery.And -> Row(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            query.queries.forEach { QueryView(it, topLevel = false) }
        }

        is SearchQuery.Or -> Row(
            modifier = borderModifier.padding(vertical = 2.dp, horizontal = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            query.queries.forEachIndexed { index, subQuery ->
                if (index != 0) Text("+")
                QueryView(subQuery, topLevel = false)
            }
        }

        is SearchQuery.Not -> Row(
            modifier = borderModifier.padding(vertical = 2.dp, horizontal = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("-")
            QueryView(query.query, topLevel = false)
        }
    }
}

@Composable
private fun Scrim(color: Color, onDismiss: () -> Unit, visible: Boolean) {
    val alpha by animateFloatAsState(if (visible) 1f else 0f, animationSpec = tween(220), label = "scrimAlpha")

    // 展开的第一帧即拦截背景点击，不能等遮罩开始变暗后才加入命中区域。
    if (!visible && alpha == 0f) return

    Canvas(
        Modifier
            .fillMaxSize()
            .then(if (visible) Modifier.focusProperties { canFocus = false }.clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss,
            ) else Modifier)
    ) {
        drawRect(color = color, alpha = alpha)
    }
}

/**
 * Floating search bar that expands over [content].
 *
 * [topOffset] is driven by the result list's nested scroll so the bar slides
 * away as you scroll down.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HitomiSearchBar(
    query: SearchQuery?,
    onQueryChange: (SearchQuery?) -> Unit,
    topOffset: Int,
    onTopOffsetChange: (Int) -> Unit,
    state: HitomiSearchBarState,
    onStateChange: (HitomiSearchBarState) -> Unit,
    onOpenGallery: (Int) -> Unit,
    actions: @Composable RowScope.() -> Unit,
    navigationIcon: (@Composable () -> Unit)? = null,
    onExpandedChange: (Boolean) -> Unit = {},
    backRequest: Int = 0,
    content: @Composable () -> Unit,
) {
    val isFocused = state != HitomiSearchBarState.NORMAL

    val screenCovered = LocalScreenCovered.current
    LaunchedEffect(isFocused, screenCovered) { onExpandedChange(isFocused && !screenCovered) }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { onExpandedChange(false) } }

    val simplified = settings.value.simplifiedSearch

    val controller = remember(query, simplified) {
        if (simplified) SimpleQueryController(query)
        else QueryEditorController(query.toEditableState())
    }

    val focusManager = LocalFocusManager.current
    val softwareKeyboard = LocalSoftwareKeyboardController.current
    var retiringEditor by remember { mutableStateOf(false) }
    var retiringState by remember { mutableStateOf(HitomiSearchBarState.SEARCH) }
    val blockInput = remember { TagInputState() }
    val editing = state == HitomiSearchBarState.SEARCH || state == HitomiSearchBarState.FILTERS
    var editorInputActive by remember { mutableStateOf(false) }
    var editorHasOpened by remember { mutableStateOf(false) }
    var languageMenuExpanded by remember { mutableStateOf(false) }
    var languageMenuDismissedAt by remember { mutableLongStateOf(0L) }
    val setLanguageMenuExpanded: (Boolean) -> Unit = { value ->
        if (!value && languageMenuExpanded) {
            languageMenuDismissedAt = android.os.SystemClock.uptimeMillis()
        }
        languageMenuExpanded = value
    }
    LaunchedEffect(state, screenCovered) {
        if (state != HitomiSearchBarState.SEARCH || screenCovered) setLanguageMenuExpanded(false)
    }
    val imeLifecycle = LocalSearchImeLifecycle.current
    val imeExitFinished = if (android.os.Build.VERSION.SDK_INT >= 30 && imeLifecycle != null) {
        !imeLifecycle.visible && !imeLifecycle.animating
    } else WindowInsets.ime.getBottom(LocalDensity.current) == 0
    LaunchedEffect(retiringEditor, imeExitFinished) {
        if (retiringEditor && imeExitFinished) {
            focusManager.clearFocus(force = true)
            retiringEditor = false
            editorInputActive = false
        }
    }

    val updateState: (HitomiSearchBarState) -> Unit = updateState@ { target ->
        if (target == state) return@updateState
        val resumeRetiredInput = retiringEditor && (target == HitomiSearchBarState.SEARCH || target == HitomiSearchBarState.FILTERS)
        if (state == HitomiSearchBarState.FILTERS) {
            blockInput.pendingTag?.let(DefaultQuery::ban)
            blockInput.clear()
        }
        // 面板立即收起；输入节点等系统退场完成再释放，避免中途重建输入连接。
        if (target == HitomiSearchBarState.NORMAL) {
            retiringState = state
            retiringEditor = editing && editorInputActive
            softwareKeyboard?.hide()
        } else if (target == HitomiSearchBarState.SEARCH || target == HitomiSearchBarState.FILTERS) {
            retiringEditor = false
        } else {
            retiringEditor = false
            editorInputActive = false
        }
        onStateChange(target)
        // Publish the new window owner before resuming a retiring input request.
        if (resumeRetiredInput) softwareKeyboard?.show()
    }

    LaunchedEffect(screenCovered) {
        if (screenCovered && !retiringEditor) focusManager.clearFocus(force = true)
    }

    LaunchedEffect(state) {
        if (isFocused && topOffset != 0) {
            AnimationState(Int.VectorConverter, topOffset).animateTo(0) {
                onTopOffsetChange(value)
            }
        }

        // Collapsing commits whatever the editor currently holds.
        if (state == HitomiSearchBarState.NORMAL) {
            val committed = controller.commitQuery()

            // Entering composition commits the query already showing, which
            // is not a search anyone just ran.
            if (committed != null && committed != query) searchHistory.add(committed)

            onQueryChange(committed)
        }
    }

    val handleBack by rememberUpdatedState(newValue = {
        when (state) {
            HitomiSearchBarState.FILTERS, HitomiSearchBarState.HISTORY -> updateState(HitomiSearchBarState.SEARCH)
            HitomiSearchBarState.SEARCH -> updateState(HitomiSearchBarState.NORMAL)
            HitomiSearchBarState.NORMAL -> Unit
        }
    })
    BackHandler(isFocused && !LocalScreenCovered.current) { handleBack() }
    // Native Scene back can arrive before Compose has registered its BackHandler.
    // Deliver it to this same state machine without recursively redispatching Activity back.
    LaunchedEffect(backRequest) { if (backRequest > 0 && isFocused && !screenCovered) handleBack() }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        // The card is placed below the status bar, which this box spans, so the
        // expanded height has to leave that strip out to stay on screen.
        val statusBarHeight = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        val targetImeHeight = with(LocalDensity.current) { WindowInsets.imeAnimationTarget.getBottom(this).toDp() }
        val availableHeight = (maxHeight - statusBarHeight - targetImeHeight).coerceAtLeast(64.dp)
        val editorAvailableHeight = minOf(360.dp, availableHeight) - 16.dp

        val transition = updateTransition(isFocused, label = "searchBarFocused")
        // Keep drawing the closing editor until the card has actually clipped
        // back to its bar. Input lifetime and visual lifetime are independent.
        val editorRevealed = isFocused || transition.currentState
        val width by transition.animateDp(label = "searchBarWidth") { focused ->
            if (focused) min(maxWidth, 1000.dp) else maxWidth
        }
        val height = transition.animateDp(transitionSpec = { tween(200, easing = FastOutSlowInEasing) }, label = "searchBarHeight") { focused ->
            if (focused) minOf(360.dp, availableHeight) else 64.dp
        }

        content()

        Scrim(
            color = MaterialTheme.colorScheme.scrim.copy(alpha = 0.32f),
            onDismiss = {
                val justDismissed = android.os.SystemClock.uptimeMillis() - languageMenuDismissedAt < 450L
                if (languageMenuExpanded) {
                    setLanguageMenuExpanded(false)
                } else if (!justDismissed) {
                    updateState(HitomiSearchBarState.NORMAL)
                }
            },
            visible = isFocused,
        )

        val interactionSource = remember { MutableInteractionSource() }

        ElevatedCard(
            modifier = Modifier
                .statusBarsPadding()
                .width(width)
                .layout { measurable, constraints ->
                    val pixels = height.value.roundToPx().coerceIn(constraints.minHeight, constraints.maxHeight)
                    val child = measurable.measure(constraints.copy(minHeight = pixels, maxHeight = pixels))
                    layout(child.width, child.height) { child.place(0, 0) }
                }
                .padding(8.dp)
                .align(Alignment.TopCenter)
                .absoluteOffset { IntOffset(0, topOffset) }
                .clickable(
                    interactionSource = interactionSource,
                    indication = null,
                ) {
                    when (state) {
                        HitomiSearchBarState.NORMAL -> updateState(HitomiSearchBarState.SEARCH)
                        // Empty space inside the editor belongs to the editor. Only
                        // the outside scrim/back/submit dismisses an expanded panel.
                        HitomiSearchBarState.SEARCH,
                        HitomiSearchBarState.FILTERS,
                        HitomiSearchBarState.HISTORY -> Unit
                    }
                },
            shape = RoundedCornerShape(4.dp),
            elevation = CardDefaults.elevatedCardElevation(if (isFocused) 16.dp else 8.dp),
            colors = CardDefaults.elevatedCardColors(
                containerColor = colorResource(R.color.gallery_card),
            ),
        ) {
            val editorInteractive = editing && !screenCovered && !retiringEditor
            androidx.compose.runtime.SideEffect { if (editorInteractive) { editorInputActive = true; editorHasOpened = true } }
            val liveInteractive = rememberUpdatedState(editorInteractive || retiringEditor || (editing && editorInputActive))
            val expandedEditorHeight = with(LocalDensity.current) { editorAvailableHeight.roundToPx().coerceAtLeast(1) }
            AnimatedContent(
                // Expand/collapse already has its own height animation. Only history
                // switches content; toggling the editor must not start a second size transition.
                targetState = state == HitomiSearchBarState.HISTORY,
                modifier = Modifier.fillMaxSize(),
                transitionSpec = { (fadeIn(tween(100)) togetherWith fadeOut(tween(80))).using(null) },
                label = "searchPanelContent",
            ) { showHistory ->
            val displayState = if (showHistory) HitomiSearchBarState.HISTORY else if (retiringEditor) retiringState
                else if (state == HitomiSearchBarState.HISTORY) HitomiSearchBarState.SEARCH else state
            when (displayState) {
                HitomiSearchBarState.NORMAL,
                HitomiSearchBarState.SEARCH,
                HitomiSearchBarState.FILTERS -> Box(Modifier.fillMaxSize()) {
                val parked = retiringEditor || displayState == HitomiSearchBarState.NORMAL
                val blocking = (if (displayState == HitomiSearchBarState.NORMAL) retiringState else displayState) == HitomiSearchBarState.FILTERS
                // Create lazily on the first open, then retain the non-input structure.
                // A parked editor has no input connection, touch target or semantics.
                if (editorHasOpened || displayState != HitomiSearchBarState.NORMAL) {
                Column(Modifier.fillMaxSize()
                    .layout { measurable, constraints ->
                        // Measure the editor at its final size once. The surrounding
                        // card reveals/clips it; footer and suggestions never reflow
                        // through the collapsed bar during the height animation.
                        val child = measurable.measure(constraints.copy(minHeight = expandedEditorHeight, maxHeight = expandedEditorHeight))
                        layout(constraints.maxWidth, constraints.maxHeight) {
                            // Keep the retiring input placed until the IME completes.
                            // Afterwards an unplaced editor cannot intercept collapsed-bar taps.
                            if (!parked || retiringEditor || editorRevealed) child.place(0, 0)
                        }
                    }
                    .then(if (parked) Modifier.clearAndSetSemantics { } else Modifier)
                    .alpha(if (parked && !editorRevealed) 0f else 1f)) {
                    val editorModifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()

                    when (controller) {
                        is QueryEditorController -> QueryEditor(
                            controller = controller,
                            onOpenGallery = onOpenGallery,
                            onSubmit = { updateState(HitomiSearchBarState.NORMAL) },
                            modifier = editorModifier,
                            autoFocus = liveInteractive.value,
                            blocking = blocking,
                            blockInput = blockInput,
                            onBlockBack = { updateState(HitomiSearchBarState.SEARCH) },
                        )

                        is SimpleQueryController -> SimpleQueryEditor(
                            controller = controller,
                            onOpenGallery = onOpenGallery,
                            onSubmit = { updateState(HitomiSearchBarState.NORMAL) },
                            modifier = editorModifier,
                            autoFocus = liveInteractive.value,
                            blocking = blocking,
                            blockInput = blockInput,
                            onBlockBack = { updateState(HitomiSearchBarState.SEARCH) },
                        )
                    }

                    HorizontalDivider()

                    SearchCardFooter(
                        onHistoryClick = {
                            setLanguageMenuExpanded(false)
                            updateState(HitomiSearchBarState.HISTORY)
                        },
                        onFiltersClick = {
                            setLanguageMenuExpanded(false)
                            updateState(if (blocking) HitomiSearchBarState.SEARCH else HitomiSearchBarState.FILTERS)
                        },
                        onClearClick = controller::clear,
                        clearEnabled = !controller.isEmpty,
                        blocking = blocking,
                        active = !parked && !screenCovered,
                        languageMenuExpanded = languageMenuExpanded,
                        onLanguageMenuExpandedChange = setLanguageMenuExpanded,
                    )
                }
                }
                if (retiringEditor || (!isFocused && editorRevealed)) {
                    // Retired content may still be clipped away visually; it must
                    // never receive a tag selection during that closing interval.
                    Box(Modifier.matchParentSize().clickable(interactionSource = interactionSource, indication = null) {
                        updateState(HitomiSearchBarState.SEARCH)
                    })
                }
                if (retiringEditor || displayState == HitomiSearchBarState.NORMAL) {
                    Box(Modifier.fillMaxWidth().height(48.dp).background(colorResource(R.color.gallery_card))) {
                        Normal(query, simplified, actions, navigationIcon)
                    }
                }
                }

                HitomiSearchBarState.HISTORY -> SearchHistoryList(
                    onBack = { updateState(HitomiSearchBarState.SEARCH) },
                    onPick = { picked ->
                        controller.replaceWith(picked)
                        updateState(HitomiSearchBarState.SEARCH)
                    },
                    modifier = Modifier.fillMaxSize(),
                )


            }
            }
        }
    }
}
