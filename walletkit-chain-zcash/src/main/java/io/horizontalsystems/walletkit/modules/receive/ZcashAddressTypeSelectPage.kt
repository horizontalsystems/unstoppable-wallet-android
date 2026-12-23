package io.horizontalsystems.walletkit.modules.receive

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.horizontalsystems.designkit.theme.ComposeAppTheme
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.core.AdapterState
import io.horizontalsystems.walletkit.core.App
import io.horizontalsystems.walletkit.core.adapters.zcash.ZcashAdapter
import io.horizontalsystems.walletkit.entities.Wallet
import io.horizontalsystems.walletkit.helpers.HudHelper
import io.horizontalsystems.walletkit.modules.nav3.HSNavigation
import io.horizontalsystems.walletkit.modules.nav3.HSPage
import io.horizontalsystems.walletkit.serializers.HSScreenKClassSerializer
import io.horizontalsystems.walletkit.ui.compose.TranslatableString
import io.horizontalsystems.walletkit.ui.compose.components.HsDivider
import io.horizontalsystems.walletkit.ui.compose.components.MenuItem
import io.horizontalsystems.walletkit.ui.compose.components.VSpacer
import io.horizontalsystems.walletkit.uiv3.TestTags
import io.horizontalsystems.walletkit.uiv3.components.HSScaffold
import io.horizontalsystems.walletkit.uiv3.components.cell.CellMiddleInfo
import io.horizontalsystems.walletkit.uiv3.components.cell.CellPrimary
import io.horizontalsystems.walletkit.uiv3.components.cell.CellRightNavigation
import io.horizontalsystems.walletkit.uiv3.components.cell.hs
import io.horizontalsystems.walletkit.uiv3.components.info.TextBlock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlin.reflect.KClass

@Serializable
data class ZcashAddressTypeSelectPage(val input: Input) : HSPage() {
    @Composable
    override fun GetContent(navigation: HSNavigation) {
        val wallet = input.wallet
        val view = LocalView.current
        val scope = rememberCoroutineScope()
        val adapter = remember(wallet) { App.adapterManager.getAdapterForWallet<ZcashAdapter>(wallet) }
        // Decided without asking the SDK for the address itself, which would hand it out.
        val postQuantumOffered by produceState(initialValue = false, adapter) {
            value = withContext(Dispatchers.IO) { adapter?.isPostQuantumAddressOffered() == true }
        }

        fun openReceive(addressKind: ReceiveAddressKind) {
            navigation.slideFromRight(
                ReceivePage(ReceivePage.Input(
                    wallet = wallet,
                    receiveEntryPointDestId = input.receiveEntryPointDestId,
                    addressKind = addressKind
                ))
            )
        }

        ZcashAddressTypeSelectScreen(
            postQuantumOffered = postQuantumOffered,
            onZcashAddressTypeClick = { addressKind ->
                if (addressKind != ReceiveAddressKind.PostQuantum) {
                    openReceive(addressKind)
                } else {
                    // The address is issued on first use, which the wallet does only when
                    // synced; the page opens once the address is there to show.
                    scope.launch {
                        val address = withContext(Dispatchers.IO) { adapter?.getPostQuantumReceiveAddress() }
                        when {
                            address != null -> openReceive(addressKind)
                            adapter?.balanceState != AdapterState.Synced ->
                                HudHelper.showErrorMessage(view, R.string.Transactions_WaitForSync)
                            else -> HudHelper.showErrorMessage(view, R.string.SyncError)
                        }
                    }
                }
            },
            onBackPress = {
                navigation.removeLastOrNull()
            })
    }

    @Serializable
    data class Input(
        val wallet: Wallet,
        @Serializable(with = HSScreenKClassSerializer::class) val receiveEntryPointDestId: KClass<out HSPage>? = null
    )
}

@Composable
fun ZcashAddressTypeSelectScreen(
    postQuantumOffered: Boolean,
    onZcashAddressTypeClick: (ReceiveAddressKind) -> Unit,
    onBackPress: () -> Unit,
    closeModule: (() -> Unit)? = null,
) {
    HSScaffold(
        title = stringResource(R.string.Balance_Receive_AddressType),
        onBack = onBackPress,
        menuItems = if (closeModule == null) emptyList() else
            listOf(
                MenuItem(
                    title = TranslatableString.ResString(R.string.Button_Close),
                    icon = R.drawable.close_24,
                    onClick = closeModule
                )
            )
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(ComposeAppTheme.colors.lawrence)
                .verticalScroll(rememberScrollState())
        ) {
            Column(
                modifier = Modifier
                    .background(ComposeAppTheme.colors.tyler)
                    .fillMaxWidth()
            ) {
                TextBlock(
                    stringResource(R.string.Balance_Receive_AddressTypeZcashDescription)
                )
                VSpacer(20.dp)
            }

            CellPrimary(
                middle = {
                    CellMiddleInfo(
                        title = stringResource(R.string.Balance_Zcash_Shielded).hs,
                        subtitle = stringResource(R.string.Balance_Zcash_ShieldedDescription).hs,
                    )
                },
                right = {
                    CellRightNavigation()
                },
                onClick = {
                    onZcashAddressTypeClick.invoke(ReceiveAddressKind.Default)
                },
                modifier = Modifier.testTag(TestTags.zcashAddressTypeSelect("shielded")),
            )
            HsDivider()
            CellPrimary(
                middle = {
                    CellMiddleInfo(
                        title = stringResource(R.string.Balance_Zcash_Transparent).hs,
                        subtitle = stringResource(R.string.Balance_Zcash_TransparentDescription).hs,
                    )
                },
                right = {
                    CellRightNavigation()
                },
                onClick = {
                    onZcashAddressTypeClick.invoke(ReceiveAddressKind.Transparent)
                },
                modifier = Modifier.testTag(TestTags.zcashAddressTypeSelect("transparent")),
            )
            HsDivider()
            if (postQuantumOffered) {
                CellPrimary(
                    middle = {
                        CellMiddleInfo(
                            title = stringResource(R.string.Balance_Zcash_PostQuantum).hs,
                            subtitle = stringResource(R.string.Balance_Zcash_PostQuantumDescription).hs,
                        )
                    },
                    right = {
                        CellRightNavigation()
                    },
                    onClick = {
                        onZcashAddressTypeClick.invoke(ReceiveAddressKind.PostQuantum)
                    },
                    modifier = Modifier.testTag(TestTags.zcashAddressTypeSelect("pq_transparent")),
                )
                HsDivider()
            }

            VSpacer(32.dp)
        }
    }
}
