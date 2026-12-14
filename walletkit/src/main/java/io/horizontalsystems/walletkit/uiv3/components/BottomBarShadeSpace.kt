package io.horizontalsystems.walletkit.uiv3.components

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

// How far the shade of a bottom bar's buttons (ButtonsGroupWithShade) reaches over the content.
internal val BottomBarShadeHeight = 24.dp

// The shade of the bottom bar is drawn over the end of the page content, so that scrolling
// content fades out under it. Scrolling content ends with this, or its last part would stay
// under the shade.
@Composable
fun BottomBarShadeSpace(modifier: Modifier = Modifier) {
    Spacer(modifier = modifier.height(BottomBarShadeHeight))
}
