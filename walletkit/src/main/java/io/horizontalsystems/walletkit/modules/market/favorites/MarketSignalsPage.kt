package io.horizontalsystems.walletkit.modules.market.favorites

import io.horizontalsystems.walletkit.modules.evmfee.ButtonsGroupShadeSpace
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.horizontalsystems.designkit.components.HSButton
import io.horizontalsystems.designkit.theme.ComposeAppTheme
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.modules.evmfee.ButtonsGroupWithShade
import io.horizontalsystems.walletkit.modules.nav3.HSNavigation
import io.horizontalsystems.walletkit.modules.nav3.HSPage
import io.horizontalsystems.walletkit.modules.nav3.LocalResultEventBus
import io.horizontalsystems.walletkit.ui.compose.TranslatableString
import io.horizontalsystems.walletkit.ui.compose.components.InfoText
import io.horizontalsystems.walletkit.ui.compose.components.MenuItem
import io.horizontalsystems.walletkit.ui.compose.components.RowUniversal
import io.horizontalsystems.walletkit.ui.compose.components.SectionItemPosition
import io.horizontalsystems.walletkit.ui.compose.components.SectionUniversalItem
import io.horizontalsystems.walletkit.ui.compose.components.SignalBadge
import io.horizontalsystems.walletkit.ui.compose.components.TextImportantWarning
import io.horizontalsystems.walletkit.ui.compose.components.VSpacer
import io.horizontalsystems.walletkit.ui.compose.components.sectionItemBorder
import io.horizontalsystems.walletkit.ui.compose.components.subhead2_leah
import io.horizontalsystems.walletkit.uiv3.components.HSScaffold
import io.horizontalsystems.marketkit.models.Analytics.TechnicalAdvice.Advice
import kotlinx.serialization.Serializable

@Serializable
data object MarketSignalsPage : HSPage(accessibleWhileLocked = true) {
    @Composable
    override fun GetContent(navigation: HSNavigation) {
        MarketSignalsScreen(navigation)
    }

    data class Result(val enabled: Boolean)
}

@Composable
fun MarketSignalsScreen(navigation: HSNavigation) {
    val resultEventBus = LocalResultEventBus.current
    HSScaffold(
        title = stringResource(R.string.Market_Signals),
        onBack = navigation::removeLastOrNull,
        menuItems = listOf(
            MenuItem(
                title = TranslatableString.ResString(R.string.Button_Close),
                icon = R.drawable.close_24,
                onClick = navigation::removeLastOrNull
            )
        ),
        bottomBar = {
            ButtonsGroupWithShade {
                HSButton(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp),
                    title = stringResource(R.string.Market_Signal_TurnOn),
                    onClick = {
                        resultEventBus.sendResult(MarketSignalsPage.Result(true))
                        navigation.removeLastOrNull()
                    }
                )
            }
        },
    ) {
        Column {
            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 16.dp),
            ) {
                item {
                    InfoText(
                        text = stringResource(R.string.Market_Signal_Description),
                        paddingStart = 16.dp,
                        paddingEnd = 16.dp
                    )
                    VSpacer(height = 24.dp)
                }

                val signals = listOf(Advice.StrongBuy, Advice.Buy, Advice.Neutral, Advice.Sell, Advice.StrongSell, Advice.Overbought)
                signals.forEachIndexed { index, signal ->
                    val position: SectionItemPosition = when (index) {
                        0 -> SectionItemPosition.First
                        signals.size - 1 -> SectionItemPosition.Last
                        else -> SectionItemPosition.Middle
                    }

                    item {
                        SectionUniversalItem(borderTop = index != 0) {
                            RowUniversal(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .then(Modifier.sectionItemBorder(0.5.dp, ComposeAppTheme.colors.blade, 12.dp, position)),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .padding(horizontal = 16.dp)
                                        .height(40.dp)
                                        .width(77.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    SignalBadge(signal)
                                }
                                subhead2_leah(
                                    modifier = Modifier
                                        .padding(end = 16.dp),
                                    text = stringResource(id = signal.descriptionResId)
                                )
                            }
                        }
                    }
                }

                item {
                    VSpacer(height = 16.dp)
                    TextImportantWarning(text = stringResource(id = R.string.Market_Signal_Warning))
                    ButtonsGroupShadeSpace()
                }
            }
        }
    }
}

val Advice.descriptionResId: Int
    get() = when (this) {
        Advice.StrongBuy -> R.string.Market_Signal_StrongBuy_Description
        Advice.Buy -> R.string.Market_Signal_Buy_Description
        Advice.Neutral -> R.string.Market_Signal_Neutral_Descripion
        Advice.Sell -> R.string.Market_Signal_Sell_Description
        Advice.StrongSell -> R.string.Market_Signal_StrongSell_Description
        Advice.Oversold,
        Advice.Overbought -> R.string.Market_Signal_Risky_Description
    }
