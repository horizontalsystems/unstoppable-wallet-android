package io.horizontalsystems.walletkit.uiv3.components.cell

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Icon
import androidx.compose.material.Text
import androidx.compose.material.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.horizontalsystems.designkit.components.drawLoaderRing
import io.horizontalsystems.designkit.components.rememberLoaderRotation
import io.horizontalsystems.designkit.theme.ComposeAppTheme
import io.horizontalsystems.marketkit.models.Token
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.core.imageUrl
import io.horizontalsystems.walletkit.core.isNative
import io.horizontalsystems.walletkit.ui.compose.components.CoinImage
import io.horizontalsystems.walletkit.ui.compose.components.HsImage

private val badgeBorder = 1.dp

private const val UNSYNCED_ICON_ALPHA = 0.3f
private val syncingRingWidth = 2.dp
private const val SYNCING_TRACK_ALPHA = 0.06f

// warning_filled_24 insets its octagon by 2 of the 24 viewport units on every side, so a layer has
// to be scaled by this much for the octagon itself — rather than its bounding box — to come out at
// the intended size. Both layers overflow the badge box, hence requiredSize: a plain size() would
// be coerced into the box's constraints and both would collapse to the same size, erasing the
// border entirely.
private const val syncFailedGlyphScale = 24f / 20f

private val badgeIconShape = RoundedCornerShape(4.dp)
private val badgePlateShape = RoundedCornerShape(4.dp + badgeBorder)

/** The coin icon's layout size and how its chain badge is sized and placed against it. */
data class CoinIconSize(
    val icon: Dp,
    val badgeIcon: Dp,
    // The badge hangs past the coin icon so it reads as a separate mark rather than a hole punched
    // into it. The icon keeps its layout size, so the overhang eats into the neighbouring gap.
    val badgeOverhang: Dp,
) {
    companion object {
        val Cell = CoinIconSize(icon = 40.dp, badgeIcon = 16.dp, badgeOverhang = 3.dp)
        val Compact = CoinIconSize(icon = 32.dp, badgeIcon = 12.dp, badgeOverhang = 2.dp)
    }
}

/**
 * Coin icon with the blockchain it lives on marked in the bottom-right corner.
 *
 * A failed sync takes over that corner: the chain is implied by the coin the row already names,
 * while the failure is the thing the user has to act on. While [syncing], the loader's ring turns
 * around the icon's edge, with [syncingPercent] over the dimmed icon when the chain reports one;
 * the chain badge stays at full strength in front of both.
 */
@Composable
fun CellLeftCoinIcon(
    token: Token?,
    syncing: Boolean = false,
    syncingPercent: Int? = null,
    syncFailed: Boolean = false,
    onClickSyncError: (() -> Unit)? = null,
    size: CoinIconSize = CoinIconSize.Cell,
) {
    val iconSize = size.icon
    val badgeIconSize = size.badgeIcon
    val badgeSize = badgeIconSize + badgeBorder * 2
    val syncFailedIconSize = badgeIconSize * syncFailedGlyphScale
    val syncFailedBorderSize = badgeSize * syncFailedGlyphScale
    val iconAlpha = if (syncing || syncFailed) UNSYNCED_ICON_ALPHA else 1f

    val clickable = if (syncFailed && onClickSyncError != null) {
        Modifier.clickable(
            interactionSource = remember { MutableInteractionSource() },
            indication = ripple(bounded = false, color = ComposeAppTheme.colors.leah),
            onClick = onClickSyncError
        )
    } else {
        Modifier
    }

    Box(modifier = Modifier.size(iconSize).then(clickable)) {
        CoinImage(
            token = token,
            modifier = Modifier
                .size(iconSize)
                .alpha(iconAlpha),
        )

        if (syncing) {
            SyncingRing(syncingPercent)
        }

        when {
            // The border traces the octagon instead of sitting behind it as a plate: it is the same
            // silhouette grown by the border width. It has to be the solid one, so that it also
            // backs the exclamation mark, which is a cut-out in the red layer above.
            syncFailed -> Badge(badgeSize, size.badgeOverhang) {
                Icon(
                    modifier = Modifier.requiredSize(syncFailedBorderSize),
                    painter = painterResource(R.drawable.warning_octagon_24),
                    contentDescription = null,
                    tint = ComposeAppTheme.colors.lawrence,
                )
                Icon(
                    modifier = Modifier.requiredSize(syncFailedIconSize),
                    painter = painterResource(R.drawable.warning_filled_24),
                    contentDescription = stringResource(R.string.BalanceSyncError_Title),
                    tint = ComposeAppTheme.colors.lucian,
                )
            }

            token != null && !token.type.isNative -> Badge(badgeSize, size.badgeOverhang) {
                Box(
                    modifier = Modifier
                        .size(badgeSize)
                        .background(ComposeAppTheme.colors.lawrence, badgePlateShape)
                )
                HsImage(
                    url = token.blockchainType.imageUrl,
                    placeholder = R.drawable.ic_platform_placeholder_24,
                    modifier = Modifier
                        .size(badgeIconSize)
                        .clip(badgeIconShape),
                )
            }
        }
    }
}

@Composable
private fun BoxScope.SyncingRing(percent: Int?) {
    val rotation = rememberLoaderRotation()
    val color = ComposeAppTheme.colors.orange
    val trackColor = ComposeAppTheme.colors.leah.copy(alpha = SYNCING_TRACK_ALPHA)

    Box(
        modifier = Modifier
            .matchParentSize()
            .drawBehind {
                drawLoaderRing(
                    rotation = rotation.value,
                    strokeWidth = syncingRingWidth.toPx(),
                    color = color,
                    trackColor = trackColor,
                )
            }
    )

    if (percent != null) {
        Text(
            modifier = Modifier.align(Alignment.Center),
            text = "$percent%",
            style = ComposeAppTheme.typography.captionSB,
            color = ComposeAppTheme.colors.leah,
            maxLines = 1,
        )
    }
}

/**
 * Positions a badge in the icon's bottom-right corner. The badge draws its own border, because the
 * border follows the badge's own outline — a rounded square for a chain icon, the octagon for a
 * failed sync.
 */
@Composable
private fun BoxScope.Badge(badgeSize: Dp, badgeOverhang: Dp, content: @Composable () -> Unit) {
    Box(
        modifier = Modifier
            .align(Alignment.BottomEnd)
            .offset(x = badgeOverhang, y = badgeOverhang)
            .size(badgeSize),
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}
