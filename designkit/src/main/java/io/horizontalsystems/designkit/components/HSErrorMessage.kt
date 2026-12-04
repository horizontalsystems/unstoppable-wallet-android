package io.horizontalsystems.designkit.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.Icon
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.horizontalsystems.designkit.R
import io.horizontalsystems.designkit.theme.ComposeAppTheme

/**
 * Figma "Cards / Error message": what a screen shows in place of its content
 * when there is nothing to list or loading failed.
 *
 * @param buttons the actions under the text. Figma gives them as
 * Secondary / Small / Transparent buttons, see [HSErrorMessageButton].
 */
@Composable
fun HSErrorMessage(
    icon: Painter,
    modifier: Modifier = Modifier,
    title: String? = null,
    subtitle: String? = null,
    iconContentDescription: String? = null,
    buttons: (@Composable ColumnScope.() -> Unit)? = null,
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Icon(
                modifier = Modifier
                    .padding(16.dp)
                    .size(72.dp),
                painter = icon,
                contentDescription = iconContentDescription,
                tint = ComposeAppTheme.colors.grey,
            )
            if (title != null || subtitle != null) {
                Column(
                    modifier = Modifier.widthIn(max = 264.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    title?.let {
                        Text(
                            text = it,
                            color = ComposeAppTheme.colors.leah,
                            style = ComposeAppTheme.typography.headline2,
                            textAlign = TextAlign.Center,
                        )
                    }
                    subtitle?.let {
                        Text(
                            text = it,
                            color = ComposeAppTheme.colors.grey,
                            style = ComposeAppTheme.typography.subheadR,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }
        buttons?.let {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
                content = it,
            )
        }
    }
}

/** The button of an [HSErrorMessage]: Secondary / Small / Transparent. */
@Composable
fun HSErrorMessageButton(
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    HSButton(
        modifier = modifier,
        variant = ButtonVariant.Secondary,
        style = ButtonStyle.Transparent,
        size = ButtonSize.Small,
        title = title,
        onClick = onClick,
    )
}

@Preview
@Composable
private fun Preview_ErrorMessage() {
    ComponentPreview {
        HSErrorMessage(
            icon = painterResource(R.drawable.warning_filled_24),
            title = "Title",
            subtitle = "Please wait for the sync to finish.",
        ) {
            HSErrorMessageButton(title = "Button", onClick = {})
            HSErrorMessageButton(title = "Button", onClick = {})
        }
    }
}
