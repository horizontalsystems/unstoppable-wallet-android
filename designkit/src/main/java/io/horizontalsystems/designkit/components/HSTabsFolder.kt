package io.horizontalsystems.designkit.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.Icon
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.horizontalsystems.designkit.R
import io.horizontalsystems.designkit.theme.ComposeAppTheme

/**
 * A tab of [HSTabsFolder]. The [indicator] shows only while the tab is
 * inactive. The [modifier] goes on the tab, for a test tag.
 */
@Immutable
class HSFolderTab(
    val title: String,
    val modifier: Modifier = Modifier,
    val icon: Painter? = null,
    val indicator: IndicatorType? = null,
)

/**
 * Folder-style tabs: the active tab is a flap in the surface colour joined to
 * the content below, the others are plain labels on the page background.
 */
@Composable
fun HSTabsFolder(
    tabs: List<HSFolderTab>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scrollState = rememberScrollState()
    // Each tab's left edge and width inside the scrolled row, in pixels.
    val tabBounds = remember { mutableStateMapOf<Int, IntRange>() }

    // A selected tab that is cut off by the screen edge moves to the middle of the row,
    // or as near to it as the row can scroll. The first selection is placed without animation.
    var placed by remember { mutableStateOf(false) }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    LaunchedEffect(selectedIndex, rtl) {
        // The tabs are measured in the frame after the one that composed them.
        if (!placed) withFrameNanos { }
        val bounds = tabBounds[selectedIndex]
        if (bounds != null) {
            val centre = (bounds.first + bounds.last) / 2
            val fromLeft = (centre - scrollState.viewportSize / 2).coerceIn(0, scrollState.maxValue)
            // The bounds are measured from the left edge; a right-to-left row scrolls from the right.
            val target = if (rtl) scrollState.maxValue - fromLeft else fromLeft
            if (placed) scrollState.animateScrollTo(target, tween(SHIFT_MILLIS, easing = FadeEasing))
            else scrollState.scrollTo(target)
        }
        placed = true
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(52.dp)
            .background(ComposeAppTheme.colors.tyler)
            .horizontalScroll(scrollState)
            .padding(horizontal = 16.dp),
        // Each tab reaches over the slanted edge of the one before, so that two
        // flaps crossing over during a switch leave no gap between them.
        horizontalArrangement = Arrangement.spacedBy(-TabOverlap),
        verticalAlignment = Alignment.Bottom,
    ) {
        tabs.forEachIndexed { index, tab ->
            HSFolderButton(
                title = tab.title,
                active = index == selectedIndex,
                onClick = { onSelect(index) },
                modifier = tab.modifier.onPlaced {
                    val left = it.positionInParent().x.toInt()
                    tabBounds[index] = left..left + it.size.width
                },
                icon = tab.icon,
                indicator = tab.indicator,
            )
        }
    }
}

/**
 * The content under [HSTabsFolder], on the surface the active flap joins. On a
 * switch the old content fades out and the new one fades in, both moving
 * [ContentShift] away from the side the new tab is on. [content] is also called
 * for the tab being left, until it has faded out.
 */
@Composable
fun <T : Comparable<T>> HSTabsFolderContent(
    selectedTab: T,
    modifier: Modifier = Modifier,
    content: @Composable (tab: T) -> Unit,
) {
    val shift = with(LocalDensity.current) { ContentShift.toPx() }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl

    val transition = updateTransition(selectedTab, label = "folder tabs content")
    Box(
        modifier = modifier
            .background(ComposeAppTheme.colors.lawrence)
            // The new content lies over the old one while it is still transparent, so
            // a touch during the switch would act on content the user cannot see yet.
            .pointerInput(transition) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        if (transition.isRunning) event.changes.forEach { it.consume() }
                    }
                }
            },
        propagateMinConstraints = true,
    ) {
        transition.AnimatedContent(
            transitionSpec = {
                // +1 when the new tab is to the right of the old one.
                val side = if ((targetState > initialState) != rtl) 1 else -1
                val enter = fadeIn(
                    tween(CONTENT_IN_FADE_MILLIS, delayMillis = CONTENT_OUT_FADE_MILLIS, easing = ContentInFadeEasing)
                ) + slideInHorizontally(tween(SHIFT_MILLIS, easing = FadeEasing)) { (side * shift).toInt() }
                val exit = fadeOut(tween(CONTENT_OUT_FADE_MILLIS, easing = ContentOutFadeEasing)) +
                    slideOutHorizontally(tween(CONTENT_OUT_FADE_MILLIS, easing = ContentOutShiftEasing)) {
                        (-side * shift * ContentOutShiftShare).toInt()
                    }
                // No size animation: the content fills what the screen gives it.
                (enter togetherWith exit).using(null)
            },
        ) {
            content(it)
        }
    }
}

/**
 * One tab of [HSTabsFolder]. Its size is the same in both states, so a switch
 * moves no label: the flap fades and the whole tab shifts by 1 dp.
 */
@Composable
fun HSFolderButton(
    title: String,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: Painter? = null,
    indicator: IndicatorType? = null,
) {
    val activeFraction by animateFloatAsState(
        targetValue = if (active) 1f else 0f,
        animationSpec = tween(FADE_MILLIS, easing = FadeEasing),
        label = "folder button fade",
    )
    // Longer than the fade: the flap is already there while it settles the last pixel.
    val drop by animateFloatAsState(
        targetValue = if (active) 0f else 1f,
        animationSpec = tween(SHIFT_MILLIS, easing = ShiftEasing),
        label = "folder button shift",
    )
    val fill = ComposeAppTheme.colors.lawrence

    Box(
        modifier = modifier
            .height(43.dp)
            .selectable(
                selected = active,
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                role = Role.Tab,
                onClick = onClick,
            )
    ) {
        FolderButtonContent(
            title = title,
            icon = icon,
            color = lerp(ComposeAppTheme.colors.grey, ComposeAppTheme.colors.leah, activeFraction),
            modifier = Modifier
                .fillMaxHeight()
                .graphicsLayer { translationY = drop * InactiveDrop.toPx() }
                .drawWithCache {
                    val flap = folderButtonPath(size, density)
                    onDrawBehind { drawPath(flap, fill, alpha = activeFraction) }
                },
        )
        indicator?.let {
            HSIndicator(
                type = it,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 6.dp, end = 14.dp)
                    .graphicsLayer { alpha = 1f - activeFraction },
            )
        }
    }
}

@Composable
private fun FolderButtonContent(
    title: String,
    icon: Painter?,
    color: Color,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.padding(start = 16.dp, end = 24.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        icon?.let {
            Icon(
                modifier = Modifier.size(16.dp),
                painter = it,
                contentDescription = null,
                tint = color,
            )
        }
        Text(
            text = title,
            color = color,
            style = ComposeAppTheme.typography.subheadSB,
            maxLines = 1,
        )
    }
}

private const val FADE_MILLIS = 220
private const val SHIFT_MILLIS = 300
private val FadeEasing = CubicBezierEasing(0.4f, 0f, 0.2f, 1f)
private val ShiftEasing = CubicBezierEasing(0.2f, 0f, 0f, 1f)
private val InactiveDrop = 1.dp

private const val CONTENT_OUT_FADE_MILLIS = 90
private const val CONTENT_IN_FADE_MILLIS = 210
private val ContentOutFadeEasing = CubicBezierEasing(0.4f, 0f, 1f, 1f)
private val ContentInFadeEasing = CubicBezierEasing(0f, 0f, 0.2f, 1f)
private val ContentShift = 30.dp

// The old content moves along the same SHIFT_MILLIS curve as the new one, but it
// is invisible once its fade ends. Its move is cut there, so that it leaves the
// composition then and takes no taps while hidden: this is the part of the curve
// it covers until that moment, stretched over the fade's duration.
private const val CONTENT_OUT_TIME_SHARE = CONTENT_OUT_FADE_MILLIS.toFloat() / SHIFT_MILLIS
private val ContentOutShiftShare = FadeEasing.transform(CONTENT_OUT_TIME_SHARE)
private val ContentOutShiftEasing = Easing { fraction ->
    FadeEasing.transform(fraction * CONTENT_OUT_TIME_SHARE) / ContentOutShiftShare
}
private val TabOverlap = 4.dp

/**
 * The flap's outline: an 8dp rounded top-left corner, a flat top, and a 22dp wide
 * slanted right edge that curves off the top and runs down to the bottom-right corner.
 */
private fun folderButtonPath(size: Size, density: Float): Path {
    val w = size.width
    val h = size.height
    val radius = 8f * density
    val slantStart = w - 22f * density

    return Path().apply {
        moveTo(0f, radius)
        arcTo(Rect(0f, 0f, radius * 2, radius * 2), 180f, 90f, false)
        lineTo(slantStart + 0.89f * density, 0f)
        cubicTo(
            slantStart + 6.276f * density, 0f,
            slantStart + 11.001f * density, 3.587f * density,
            slantStart + 12.449f * density, 8.774f * density,
        )
        lineTo(w, h)
        lineTo(0f, h)
        close()
    }
}

enum class IndicatorType {
    New,
    Unread,
}

/** The 10 dp mark for something new (a green badge) or unread (a red dot). */
@Composable
fun HSIndicator(
    type: IndicatorType,
    modifier: Modifier = Modifier,
) {
    val color = when (type) {
        IndicatorType.New -> ComposeAppTheme.colors.remus
        IndicatorType.Unread -> ComposeAppTheme.colors.lucian
    }
    val badge = remember { PathParser().parsePathString(NEW_BADGE).toPath() }

    Canvas(modifier.size(SIZE.dp)) {
        when (type) {
            IndicatorType.New -> scale(size.width / SIZE, Offset.Zero) { drawPath(badge, color) }
            IndicatorType.Unread -> drawCircle(color, radius = size.width * UNREAD_RADIUS / SIZE)
        }
    }
}

private const val SIZE = 10f
private const val UNREAD_RADIUS = 4f

// The badge outline in its 10 x 10 box.
private const val NEW_BADGE =
    "M4.77776 0.431366C4.87084 0.250696 5.12916 0.250696 5.22224 0.431366L6.05115 2.04027" +
        "C6.10708 2.14883 6.23326 2.2011 6.34957 2.16388L8.07337 1.61234" +
        "C8.26694 1.55041 8.44959 1.73306 8.38766 1.92663L7.83612 3.65043" +
        "C7.7989 3.76674 7.85117 3.89292 7.95973 3.94885L9.56863 4.77776" +
        "C9.7493 4.87084 9.7493 5.12916 9.56863 5.22224L7.95973 6.05115" +
        "C7.85117 6.10708 7.7989 6.23326 7.83612 6.34957L8.38766 8.07337" +
        "C8.44959 8.26694 8.26694 8.44959 8.07337 8.38766L6.34957 7.83612" +
        "C6.23326 7.7989 6.10708 7.85117 6.05115 7.95973L5.22224 9.56863" +
        "C5.12916 9.7493 4.87084 9.7493 4.77776 9.56863L3.94885 7.95973" +
        "C3.89292 7.85117 3.76674 7.7989 3.65043 7.83612L1.92663 8.38766" +
        "C1.73306 8.44959 1.55041 8.26694 1.61234 8.07337L2.16388 6.34957" +
        "C2.2011 6.23326 2.14883 6.10708 2.04027 6.05115L0.431366 5.22224" +
        "C0.250696 5.12916 0.250696 4.87084 0.431366 4.77776L2.04027 3.94885" +
        "C2.14883 3.89292 2.2011 3.76674 2.16388 3.65043L1.61234 1.92663" +
        "C1.55041 1.73306 1.73306 1.55041 1.92663 1.61234L3.65043 2.16388" +
        "C3.76674 2.2011 3.89292 2.14883 3.94885 2.04027L4.77776 0.431366Z"

@Preview
@Composable
private fun Preview_HSTabsFolder() {
    ComposeAppTheme(darkTheme = true) {
        var selected by remember { mutableIntStateOf(0) }
        Column {
            HSTabsFolder(
                tabs = listOf(
                    HSFolderTab("One"),
                    HSFolderTab("Two", icon = painterResource(R.drawable.heart_24)),
                    HSFolderTab("Three", indicator = IndicatorType.New),
                    HSFolderTab("Four", indicator = IndicatorType.Unread),
                ),
                selectedIndex = selected,
                onSelect = { selected = it },
            )
            HSTabsFolderContent(
                selectedTab = selected,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(80.dp),
            ) {
                Text(
                    text = "Content $it",
                    modifier = Modifier.padding(16.dp),
                    color = ComposeAppTheme.colors.leah,
                    style = ComposeAppTheme.typography.subheadSB,
                )
            }
        }
    }
}
