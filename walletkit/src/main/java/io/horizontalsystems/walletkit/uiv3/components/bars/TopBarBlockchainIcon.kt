package io.horizontalsystems.walletkit.uiv3.components.bars

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import coil.compose.rememberAsyncImagePainter
import io.horizontalsystems.walletkit.R

/** A blockchain's icon for the `leadingIcon` slot of [io.horizontalsystems.walletkit.uiv3.components.HSScaffold]. */
@Composable
fun TopBarBlockchainIcon(imageUrl: String, modifier: Modifier = Modifier) {
    Image(
        painter = rememberAsyncImagePainter(
            model = imageUrl,
            error = painterResource(R.drawable.ic_platform_placeholder_32)
        ),
        contentDescription = null,
        modifier = modifier
            .size(24.dp)
            .clip(RoundedCornerShape(8.dp))
    )
}
