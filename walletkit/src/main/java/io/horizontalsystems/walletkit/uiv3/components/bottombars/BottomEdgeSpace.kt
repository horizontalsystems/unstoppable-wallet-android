package io.horizontalsystems.walletkit.uiv3.components.bottombars

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

// The height the design reserves for the gesture handle. It is a deliberate minimum, not a
// fallback: phones report a lower navigation bar in gesture navigation (about 15 dp on some),
// or none when the handle is hidden, and pinned buttons must not move closer to the screen
// edge there. Do not replace it with the navigation bar's own height.
private val MinBottomEdgeSpace = WindowInsets(bottom = 24.dp)

/**
 * Space between an element pinned to the bottom of a page and the screen edge: the navigation
 * bar's height, and at least 24 dp where the bar is lower than that.
 *
 * Both parts are window insets, so whatever an ancestor has already padded for is not added
 * again. Inside HSScaffold with three-button navigation, and inside a main tab, this adds
 * nothing; with gesture navigation it adds the room for the handle. It may be applied by a
 * container and by an element inside it without doubling.
 *
 * For pinned and floating elements only. A list reaches the screen edge and takes its room as
 * content padding.
 */
fun Modifier.bottomEdgeSpace(): Modifier = this
    .navigationBarsPadding()
    .windowInsetsPadding(MinBottomEdgeSpace)
