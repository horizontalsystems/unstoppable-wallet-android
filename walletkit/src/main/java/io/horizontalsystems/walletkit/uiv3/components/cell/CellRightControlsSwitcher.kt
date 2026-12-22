package io.horizontalsystems.walletkit.uiv3.components.cell

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.ExperimentalMaterialApi
import androidx.compose.material.Icon
import androidx.compose.material.LocalMinimumInteractiveComponentEnforcement
import androidx.compose.material.Switch
import androidx.compose.material.SwitchDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.horizontalsystems.designkit.theme.Bright
import io.horizontalsystems.designkit.theme.ComposeAppTheme
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.ui.compose.components.HSpacer

@OptIn(ExperimentalMaterialApi::class)
@Composable
fun CellRightControlsSwitcher(
    checked: Boolean,
    modifier: Modifier = Modifier,
    infoModifier: Modifier = Modifier,
    enabled: Boolean = true,
    onInfoClick: (() -> Unit)? = null,
    confirmChange: (() -> Boolean) = { true },
    onCheckedChange: (Boolean) -> Unit,
) {
    var internalChecked by remember { mutableStateOf(checked) }
    LaunchedEffect(checked) {
        if (internalChecked != checked) {
            internalChecked = checked
        }
    }

    Row(verticalAlignment = Alignment.CenterVertically) {
        onInfoClick?.let {
            Icon(
                modifier = infoModifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onInfoClick),
                painter = painterResource(R.drawable.info_filled_24),
                contentDescription = null,
                tint = ComposeAppTheme.colors.grey
            )
            HSpacer(12.dp)
        }
        CompositionLocalProvider(LocalMinimumInteractiveComponentEnforcement provides false) {
            Switch(
                modifier = modifier,
                checked = internalChecked,
                onCheckedChange = { newChecked ->
                    if (confirmChange()) {
                        internalChecked = newChecked
                        onCheckedChange(newChecked)
                    }
                },
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Bright,
                    uncheckedThumbColor = Bright,
                    checkedTrackColor = ComposeAppTheme.colors.orange,
                    uncheckedTrackColor = ComposeAppTheme.colors.andy,
                    checkedTrackAlpha = 1f,
                    uncheckedTrackAlpha = ComposeAppTheme.colors.andy.alpha,
                ),
                enabled = enabled
            )
        }
    }
}

@Preview
@Composable
fun Preview_CellRightControlsSwitcher() {
    ComposeAppTheme {
        CellRightControlsSwitcher(
            checked = true,
            onInfoClick = {},
            onCheckedChange = {}
        )
    }
}
