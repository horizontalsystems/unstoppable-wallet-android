package io.horizontalsystems.walletkit.modules.evmfee
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import io.horizontalsystems.designkit.components.ButtonSize
import io.horizontalsystems.designkit.components.ButtonVariant
import io.horizontalsystems.designkit.components.HSIconButton
import io.horizontalsystems.designkit.components.HSInput
import io.horizontalsystems.designkit.theme.ComposeAppTheme
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.core.HSCaution
import io.horizontalsystems.walletkit.core.Warning
import io.horizontalsystems.walletkit.core.ethereum.CautionViewItem
import io.horizontalsystems.walletkit.modules.multiswap.SwapInfoSheet
import io.horizontalsystems.walletkit.modules.nav3.HSNavigation
import io.horizontalsystems.walletkit.ui.compose.animations.shake
import io.horizontalsystems.walletkit.ui.compose.components.HeaderText
import io.horizontalsystems.walletkit.uiv3.components.AlertCard
import io.horizontalsystems.walletkit.uiv3.components.AlertFormat
import io.horizontalsystems.walletkit.uiv3.components.AlertType
import io.horizontalsystems.walletkit.uiv3.components.BottomBarShadeHeight
import java.math.BigDecimal

@Composable
fun NumberInputWithButtons(
    value: BigDecimal,
    decimals: Int,
    textColor: Color,
    onValueChange: (BigDecimal) -> Unit,
    onClickIncrement: () -> Unit,
    onClickDecrement: () -> Unit,
    inputModifier: Modifier = Modifier,
    minusModifier: Modifier = Modifier,
    plusModifier: Modifier = Modifier
) {
    var textState by rememberSaveable(stateSaver = TextFieldValue.Saver) {
        val text = value.toString()
        mutableStateOf(TextFieldValue(text))
    }
    var playShakeAnimation by remember { mutableStateOf(false) }

    LaunchedEffect(value) {
        textState = textState.copy(text = value.toString(), selection = TextRange("$value".length))
    }

    HSInput(
        modifier = Modifier.padding(horizontal = 16.dp),
        value = textState,
        onValueChange = { textFieldValue ->
            val newValue = textFieldValue.text.toBigDecimalOrNull() ?: BigDecimal.ZERO
            if (newValue.scale() <= decimals) {
                val currentText = textState.text
                textState = textFieldValue
                if (currentText != textFieldValue.text) {
                    onValueChange(newValue)
                }
            } else {
                playShakeAnimation = true
            }
        },
        textColor = textColor,
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        textFieldModifier = inputModifier.shake(
            enabled = playShakeAnimation,
            onAnimationFinish = { playShakeAnimation = false }
        ),
    ) {
        HSIconButton(
            icon = painterResource(id = R.drawable.minus_24),
            variant = ButtonVariant.Secondary,
            size = ButtonSize.Small,
            modifier = minusModifier,
            onClick = onClickDecrement
        )
        HSIconButton(
            icon = painterResource(id = R.drawable.plus_24),
            variant = ButtonVariant.Secondary,
            size = ButtonSize.Small,
            modifier = plusModifier,
            onClick = onClickIncrement
        )
    }
}

/**
 * Buttons pinned under scrolling content, with 16 dp under them. A shade as high as
 * [BottomBarShadeHeight] is drawn above the group, over the end of the content, so that
 * content fades out as it scrolls under the buttons. The shade takes no room: the content
 * ends with BottomBarShadeSpace to stay clear of it.
 */
@Composable
fun ButtonsGroupWithShade(
    ButtonsContent: @Composable (() -> Unit)
) {
    val background = ComposeAppTheme.colors.tyler
    val transparent = ComposeAppTheme.colors.transparent
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .drawBehind {
                val shadeHeight = BottomBarShadeHeight.toPx()
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(transparent, background),
                        startY = -shadeHeight,
                        endY = 0f
                    ),
                    topLeft = Offset(0f, -shadeHeight),
                    size = Size(size.width, shadeHeight)
                )
            }
            .background(background)
            .padding(bottom = 16.dp)
    ) {
        ButtonsContent()
    }
}

@Composable
fun Cautions(cautions: List<CautionViewItem>) {
    Column(
        modifier = Modifier
            .fillMaxSize()
    ) {
        cautions.forEach { caution ->
            val alertType = when (caution.type) {
                CautionViewItem.Type.Error -> AlertType.Critical
                CautionViewItem.Type.Warning -> AlertType.Caution
            }

            AlertCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, top = 16.dp),
                format = AlertFormat.Structured,
                type = alertType,
                text = caution.text,
                titleCustom = caution.title
            )
        }
    }
}

@Composable
fun EvmSettingsInput(
    title: String,
    info: String,
    value: BigDecimal,
    decimals: Int,
    warnings: List<Warning>,
    errors: List<Throwable>,
    navigation: HSNavigation,
    onValueChange: (BigDecimal) -> Unit,
    onClickIncrement: () -> Unit,
    onClickDecrement: () -> Unit,
    inputModifier: Modifier = Modifier,
    minusModifier: Modifier = Modifier,
    plusModifier: Modifier = Modifier
) {
    val textColor = when {
        errors.isNotEmpty() -> ComposeAppTheme.colors.lucian
        warnings.isNotEmpty() -> ComposeAppTheme.colors.jacob
        else -> ComposeAppTheme.colors.leah
    }

    EvmSettingsInput(
        title = title,
        info = info,
        value = value,
        decimals = decimals,
        textColor = textColor,
        navigation = navigation,
        onValueChange = onValueChange,
        onClickIncrement = onClickIncrement,
        onClickDecrement = onClickDecrement,
        inputModifier = inputModifier,
        minusModifier = minusModifier,
        plusModifier = plusModifier
    )
}

@Composable
fun EvmSettingsInput(
    title: String,
    info: String,
    value: BigDecimal,
    decimals: Int,
    caution: HSCaution?,
    navigation: HSNavigation,
    onValueChange: (BigDecimal) -> Unit,
    onClickIncrement: () -> Unit,
    onClickDecrement: () -> Unit
) {
    val textColor = when (caution?.type) {
        HSCaution.Type.Error -> ComposeAppTheme.colors.lucian
        HSCaution.Type.Warning -> ComposeAppTheme.colors.jacob
        else -> ComposeAppTheme.colors.leah
    }

    EvmSettingsInput(
        title = title,
        info = info,
        value = value,
        decimals = decimals,
        textColor = textColor,
        navigation = navigation,
        onValueChange = onValueChange,
        onClickIncrement = onClickIncrement,
        onClickDecrement = onClickDecrement
    )
}

@Composable
private fun EvmSettingsInput(
    title: String,
    info: String,
    value: BigDecimal,
    decimals: Int,
    textColor: Color,
    navigation: HSNavigation,
    onValueChange: (BigDecimal) -> Unit,
    onClickIncrement: () -> Unit,
    onClickDecrement: () -> Unit,
    inputModifier: Modifier = Modifier,
    minusModifier: Modifier = Modifier,
    plusModifier: Modifier = Modifier,
) {
    HeaderText(text = title) {
        navigation.slideFromBottom(
            SwapInfoSheet(SwapInfoSheet.Input(title, info))
        )
    }

    NumberInputWithButtons(
        value = value,
        decimals = decimals,
        textColor = textColor,
        onValueChange = onValueChange,
        onClickIncrement = onClickIncrement,
        onClickDecrement = onClickDecrement,
        inputModifier = inputModifier,
        minusModifier = minusModifier,
        plusModifier = plusModifier
    )
}
