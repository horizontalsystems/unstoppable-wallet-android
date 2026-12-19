package io.horizontalsystems.walletkit.modules.prepaidlinks

import android.content.Intent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.alexzhirkevich.qrose.options.QrErrorCorrectionLevel
import io.github.alexzhirkevich.qrose.rememberQrCodePainter
import io.horizontalsystems.designkit.components.ButtonStyle
import io.horizontalsystems.designkit.components.ButtonVariant
import io.horizontalsystems.designkit.components.HSButton
import io.horizontalsystems.designkit.theme.ComposeAppTheme
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.helpers.HudHelper
import io.horizontalsystems.walletkit.ui.compose.components.HSpacer
import io.horizontalsystems.walletkit.ui.compose.components.VSpacer
import io.horizontalsystems.walletkit.ui.helpers.TextHelper
import io.horizontalsystems.walletkit.uiv3.TestTags

private const val QR_WIDTH_FRACTION = 0.8f

/** Copy and Share hand the code over without showing it; the QR and the code wait for a tap. */
@Composable
internal fun PrepaidLinkShareCode(code: String, message: String?, qrShown: Boolean, onShowQr: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        ShareNotice(stringResource(R.string.PrepaidLinkShare_Warning))
        VSpacer(24.dp)
        CodeActions(code, message)
        VSpacer(24.dp)
        if (qrShown) {
            // The QR holds an app-scheme link so a phone camera opens the app; see docs/prepaid-links-real-links.md.
            CodeQr(PrepaidLinkCode.toAppLink(code, stringResource(R.string.DeeplinkScheme)) ?: code)
            VSpacer(16.dp)
            Text(
                modifier = Modifier.testTag(TestTags.PREPAID_LINK_SHARE_CODE),
                text = code,
                style = ComposeAppTheme.typography.caption,
                color = ComposeAppTheme.colors.grey,
                textAlign = TextAlign.Center,
            )
        } else {
            HSButton(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(TestTags.PREPAID_LINK_SHARE_SHOW),
                variant = ButtonVariant.Secondary,
                style = ButtonStyle.Transparent,
                title = stringResource(R.string.PrepaidLinkShare_Show),
                onClick = onShowQr,
            )
        }
    }
}

@Composable
private fun CodeQr(content: String) {
    val qrPainter = rememberQrCodePainter(content) {
        errorCorrectionLevel = QrErrorCorrectionLevel.Medium
    }
    Box(
        modifier = Modifier
            .fillMaxWidth(QR_WIDTH_FRACTION)
            .aspectRatio(1f)
            .clip(RoundedCornerShape(16.dp))
            .background(Color.White)
            .padding(12.dp),
    ) {
        Image(
            painter = qrPainter,
            contentDescription = stringResource(R.string.PrepaidLinkShare_QrDescription),
            modifier = Modifier
                .fillMaxSize()
                .testTag(TestTags.PREPAID_LINK_SHARE_QR),
            contentScale = ContentScale.Fit,
        )
    }
}

@Composable
private fun CodeActions(code: String, message: String?) {
    val context = LocalContext.current
    val view = LocalView.current
    // The code carries the message encoded; the share text repeats it so the chat shows it too.
    val shareText = listOfNotNull(message, stringResource(R.string.PrepaidLinkShare_ShareText), code)
        .joinToString("\n\n")
    Row {
        HSButton(
            modifier = Modifier
                .weight(1f)
                .testTag(TestTags.PREPAID_LINK_SHARE_COPY),
            variant = ButtonVariant.Secondary,
            style = ButtonStyle.Solid,
            title = stringResource(R.string.Button_Copy),
            onClick = {
                TextHelper.copySecret(code)
                HudHelper.showSuccessMessage(view, R.string.Hud_Text_Copied)
            },
        )
        HSpacer(12.dp)
        HSButton(
            modifier = Modifier
                .weight(1f)
                .testTag(TestTags.PREPAID_LINK_SHARE_SHARE),
            title = stringResource(R.string.Button_Share),
            onClick = {
                val send = Intent(Intent.ACTION_SEND).apply {
                    putExtra(Intent.EXTRA_TEXT, shareText)
                    type = "text/plain"
                }
                context.startActivity(Intent.createChooser(send, null))
            },
        )
    }
}
