package io.horizontalsystems.walletkit.modules.opencryptopay

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import io.horizontalsystems.designkit.components.HSButton
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.core.WatchAccountException
import io.horizontalsystems.walletkit.core.providers.Translator
import io.horizontalsystems.walletkit.core.stats.StatPage
import io.horizontalsystems.walletkit.entities.Wallet
import io.horizontalsystems.walletkit.helpers.HudHelper
import io.horizontalsystems.walletkit.modules.confirm.ConfirmTransactionScreen
import io.horizontalsystems.walletkit.modules.confirm.ErrorSheet
import io.horizontalsystems.walletkit.modules.evmfee.Cautions
import io.horizontalsystems.walletkit.modules.multiswap.DepositMaybeSentException
import io.horizontalsystems.walletkit.modules.multiswap.ui.DataFieldFee
import io.horizontalsystems.walletkit.modules.nav3.HSNavigation
import io.horizontalsystems.walletkit.modules.nav3.HSPage
import io.horizontalsystems.walletkit.modules.sendevmtransaction.SectionView
import io.horizontalsystems.walletkit.ui.compose.components.CellUniversalLawrenceSection
import io.horizontalsystems.walletkit.ui.compose.components.RowUniversal
import io.horizontalsystems.walletkit.ui.compose.components.VSpacer
import io.horizontalsystems.walletkit.ui.compose.components.rememberAsyncAction
import io.horizontalsystems.walletkit.ui.compose.components.subhead1_jacob
import io.horizontalsystems.walletkit.ui.compose.components.subhead1_leah
import io.horizontalsystems.walletkit.ui.compose.components.subhead1_lucian
import io.horizontalsystems.walletkit.ui.compose.components.subhead2_grey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.serialization.Serializable
import io.horizontalsystems.walletkit.serializers.HSScreenKClassSerializer
import kotlin.reflect.KClass

@Serializable
data class OpenCryptoPayConfirmationPage(val input: Input) : HSPage() {

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        OpenCryptoPayConfirmationScreen(navigation, input)
    }

    @Serializable
    data class Input(
        val wallet: Wallet,
        val callbackUrl: String,
        val quoteId: String,
        val paymentId: String,
        val method: String,
        val asset: String,
        val assetAmount: String,
        val merchant: String?,
        val expirationIso: String,
        val minFee: Double?,
        @Serializable(with = HSScreenKClassSerializer::class) val sendEntryPointDestId: KClass<out HSPage>,
    )
}

@Composable
private fun OpenCryptoPayConfirmationScreen(
    navigation: HSNavigation,
    input: OpenCryptoPayConfirmationPage.Input,
) {
    val viewModel = viewModel<OpenCryptoPayConfirmationViewModel>(
        factory = OpenCryptoPayConfirmationViewModel.Factory(
            wallet = input.wallet,
            callbackUrl = input.callbackUrl,
            quoteId = input.quoteId,
            paymentId = input.paymentId,
            method = input.method,
            asset = input.asset,
            assetAmount = input.assetAmount,
            merchant = input.merchant,
            expirationIso = input.expirationIso,
            minFee = input.minFee,
        )
    )
    val uiState = viewModel.uiState

    ConfirmTransactionScreen(
        title = stringResource(R.string.Send_Confirmation_Title),
        initialLoading = uiState.initialLoading,
        onClickBack = { navigation.removeLastOrNull() },
        onClickFeeSettings = null,
        onClickNonceSettings = null,
        buttonsSlot = {
            val view = LocalView.current
            val payAction = rememberAsyncAction()
            val isExpired = uiState.secondsUntilExpiry == 0

            HSButton(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp),
                title = when {
                    isExpired -> stringResource(R.string.OpenCryptoPay_Expired)
                    payAction.inProgress -> stringResource(R.string.Send_Sending)
                    else -> stringResource(R.string.Send_Confirmation_Send_Button)
                },
                onClick = {
                    payAction.run {
                        try {
                            viewModel.pay()
                            HudHelper.showSuccessMessage(view, R.string.Hud_Text_Done)
                            delay(1200)
                            navigation.removeLastUntil(input.sendEntryPointDestId, true)
                        } catch (t: CancellationException) {
                            // Leaving the screen is no failure to show
                            throw t
                        } catch (expected: DepositMaybeSentException) {
                            // The screen says so itself, in a caution that stays
                        } catch (t: Throwable) {
                            val message = when (t) {
                                is WatchAccountException ->
                                    Translator.getString(R.string.Hud_Text_ChangeWallet)

                                else -> t.message ?: t.javaClass.simpleName
                            }
                            navigation.slideFromBottom(ErrorSheet(ErrorSheet.Input(message)))
                        }
                    }
                },
                enabled = !isExpired && !payAction.inProgress && uiState.payEnabled,
            )
        }
    ) {
        uiState.sectionViewItems.forEach { section ->
            SectionView(section.viewItems, navigation, StatPage.SendConfirmation)
            VSpacer(16.dp)
        }

        val merchantRows = buildList<@Composable () -> Unit> {
            uiState.merchant?.let { name ->
                add {
                    RowUniversal(modifier = Modifier.padding(horizontal = 16.dp)) {
                        subhead2_grey(text = stringResource(R.string.OpenCryptoPay_Merchant))
                        Spacer(Modifier.weight(1f))
                        subhead1_leah(text = name, textAlign = TextAlign.End)
                    }
                }
            }
            if (uiState.url.isNotBlank()) {
                add {
                    RowUniversal(modifier = Modifier.padding(horizontal = 16.dp)) {
                        subhead2_grey(text = stringResource(R.string.OpenCryptoPay_URL))
                        Spacer(Modifier.weight(1f))
                        subhead1_leah(
                            modifier = Modifier.weight(1f, fill = false),
                            text = uiState.url,
                            textAlign = TextAlign.End,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
        if (merchantRows.isNotEmpty()) {
            CellUniversalLawrenceSection(merchantRows)
            VSpacer(16.dp)
        }

        CellUniversalLawrenceSection(
            buildList<@Composable () -> Unit> {
                uiState.secondsUntilExpiry?.let { secs ->
                    add {
                        RowUniversal(modifier = Modifier.padding(horizontal = 16.dp)) {
                            subhead2_grey(text = stringResource(R.string.OpenCryptoPay_ExpiresIn))
                            Spacer(Modifier.weight(1f))
                            if (secs == 0) {
                                subhead1_lucian(text = formatExpiry(secs))
                            } else {
                                subhead1_jacob(text = formatExpiry(secs))
                            }
                        }
                    }
                }
                add {
                    DataFieldFee(
                        navigation,
                        uiState.networkFee?.primary?.getFormattedPlain() ?: "---",
                        uiState.networkFee?.secondary?.getFormattedPlain(),
                    )
                }
            }
        )

        if (uiState.cautions.isNotEmpty()) {
            VSpacer(16.dp)
            Cautions(uiState.cautions)
        }
    }
}

private fun formatExpiry(seconds: Int): String {
    val h = seconds / 3600
    val m = (seconds % 3600) / 60
    val s = seconds % 60
    return when {
        h > 0 -> "${h}h ${m}m"
        m > 0 -> "${m}m ${s}s"
        else -> "${s}s"
    }
}
