package io.horizontalsystems.walletkit.modules.enteraddress

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Icon
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import io.horizontalsystems.designkit.components.ButtonSize
import io.horizontalsystems.designkit.components.ButtonStyle
import io.horizontalsystems.designkit.components.ButtonVariant
import io.horizontalsystems.designkit.components.HSButton
import io.horizontalsystems.designkit.components.HSErrorMessage
import io.horizontalsystems.designkit.components.HSFolderTab
import io.horizontalsystems.designkit.components.HSLoader
import io.horizontalsystems.designkit.components.HSTabsFolder
import io.horizontalsystems.designkit.components.HSTabsFolderContent
import io.horizontalsystems.designkit.theme.ComposeAppTheme
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.core.adapters.NoTrustlineError
import io.horizontalsystems.walletkit.core.address.AddressCheckResult
import io.horizontalsystems.walletkit.core.address.AddressCheckType
import io.horizontalsystems.walletkit.entities.Address
import io.horizontalsystems.walletkit.entities.DataState
import io.horizontalsystems.walletkit.modules.address.AddressParserModule
import io.horizontalsystems.walletkit.modules.address.AddressParserViewModel
import io.horizontalsystems.walletkit.modules.contacts.ContactPage
import io.horizontalsystems.walletkit.modules.nav3.HSNavigation
import io.horizontalsystems.walletkit.modules.send.address.AddressValidationError
import io.horizontalsystems.walletkit.modules.settings.security.securesend.SecureSendConfigSheet
import io.horizontalsystems.walletkit.ui.compose.components.FormsInputAddress
import io.horizontalsystems.walletkit.ui.compose.components.VSpacer
import io.horizontalsystems.walletkit.ui.compose.components.subhead2_grey
import io.horizontalsystems.walletkit.uiv3.TestTags
import io.horizontalsystems.walletkit.uiv3.components.AlertCard
import io.horizontalsystems.walletkit.uiv3.components.AlertFormat
import io.horizontalsystems.walletkit.uiv3.components.AlertType
import io.horizontalsystems.walletkit.uiv3.components.BoxBordered
import io.horizontalsystems.walletkit.uiv3.components.HSScaffold
import io.horizontalsystems.walletkit.uiv3.components.bottombars.ButtonsGroupVertical
import io.horizontalsystems.walletkit.uiv3.components.cell.CellMiddleInfo
import io.horizontalsystems.walletkit.uiv3.components.cell.CellPrimary
import io.horizontalsystems.walletkit.uiv3.components.cell.CellRightInfo
import io.horizontalsystems.walletkit.uiv3.components.cell.hs
import io.horizontalsystems.marketkit.models.Token
import io.horizontalsystems.designkit.R as DesignR

@Composable
fun EnterAddressScreen(
    navigation: HSNavigation,
    token: Token,
    title: String,
    buttonTitle: String,
    allowNull: Boolean,
    initialAddress: String?,
    description: String? = null,
    // shown while nothing is entered yet, e.g. "Enter Bitcoin Address"
    buttonTitleEmpty: String? = null,
    allowOwnAddress: Boolean = false,
    zcashTransparentOnly: Boolean = false,
    backIcon: Int? = null,
    onResult: (address: Address?, risky: Boolean, contactName: String?) -> Unit
) {
    val viewModel = viewModel<EnterAddressViewModel>(
        factory = EnterAddressViewModel.Factory(
            token = token,
            address = initialAddress,
            allowNull = allowNull,
            allowOwnAddress = allowOwnAddress,
            zcashTransparentOnly = zcashTransparentOnly,
        )
    )
    val paymentAddressViewModel = viewModel<AddressParserViewModel>(
        factory = AddressParserModule.Factory(token = token, prefilledAmount = null)
    )

    val uiState = viewModel.uiState
    // A flagged address is valid: it keeps the plain frame and only its text turns red
    val invalid = uiState.inputState is DataState.Error && !uiState.risky
    val errorDescription = when {
        !invalid -> null
        uiState.addressValidationError != null ->
            uiState.addressValidationError.getErrorMessage()
                ?: stringResource(R.string.Send_Address_Error_InvalidAddress)

        else -> uiState.inputState?.errorOrNull?.localizedMessage
    }

    HSScaffold(
        title = title,
        onBack = navigation::removeLastOrNull,
        backIcon = backIcon
    ) {
        Column(
            modifier = Modifier.windowInsetsPadding(WindowInsets.ime)
        ) {
            // The input scrolls with what is under it, so a long address on a short screen
            // cannot take the room of the button below.
            BoxWithConstraints(modifier = Modifier.weight(1f)) {
                LastFillsColumn(
                    modifier = Modifier
                        .verticalScroll(rememberScrollState())
                        .heightIn(min = maxHeight)
                ) {
                    Column {
                        description?.let {
                            subhead2_grey(
                                text = it,
                                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp)
                            )
                        }
                        FormsInputAddress(
                            modifier = Modifier
                                .padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 24.dp)
                                .testTag(TestTags.ENTER_ADDRESS_INPUT),
                            value = uiState.value,
                            hint = stringResource(id = R.string.Send_Hint_Address),
                            state = uiState.inputState,
                            showStateIcon = false,
                            error = invalid,
                            description = errorDescription,
                            textColor = if (uiState.risky) ComposeAppTheme.colors.lucian else ComposeAppTheme.colors.leah,
                            textPreprocessor = paymentAddressViewModel,
                        ) {
                            viewModel.onEnterAddress(it)
                        }
                    }

                    if (uiState.value.isBlank() || invalid) {
                        AddressSuggestions(
                            wallets = uiState.wallets,
                            contacts = uiState.contacts,
                            onAddContact = {
                                navigation.slideFromRight(ContactPage(null, null, token.blockchainType))
                            },
                            onClick = viewModel::onEnterAddress,
                        )
                    } else {
                        AddressCheck(
                            checkResults = uiState.checkResults,
                            onClick = { navigation.slideFromBottom(SecureSendConfigSheet) },
                        )
                    }
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(ComposeAppTheme.colors.lawrence)
            ) {
                ButtonsGroupVertical {
                    HSButton(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag(TestTags.ENTER_ADDRESS_SUBMIT),
                        title = when {
                            uiState.addressValidationError != null ->
                                stringResource(R.string.Send_Address_Error_InvalidAddress)

                            buttonTitleEmpty != null && uiState.value.isBlank() -> buttonTitleEmpty
                            else -> buttonTitle
                        },
                        onClick = {
                            onResult.invoke(uiState.address, uiState.risky, uiState.contactName)
                        },
                        enabled = uiState.canBeSendToAddress
                    )
                }
            }
        }
    }
}

private enum class SuggestionsTab(val title: Int, val icon: Int, val tag: String) {
    Wallets(R.string.ManageAccount_Wallets, DesignR.drawable.wallet_filled_24, "wallets"),
    Contacts(R.string.Contacts, DesignR.drawable.user_filled_24, "contacts"),
}

/**
 * The saved addresses to pick from, shown while there is no valid address in the
 * input. The Wallets tab exists only when another wallet has an address here.
 */
@Composable
private fun AddressSuggestions(
    wallets: List<SContact>,
    contacts: List<SContact>,
    onAddContact: () -> Unit,
    onClick: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tabs = SuggestionsTab.entries.filter { it != SuggestionsTab.Wallets || wallets.isNotEmpty() }
    var chosenTab by rememberSaveable { mutableStateOf<SuggestionsTab?>(null) }
    val selectedTab = chosenTab?.takeIf { it in tabs } ?: tabs.first()

    LastFillsColumn(modifier = modifier) {
        // The wallets arrive after the first frame and bring their tab with them. Keyed by
        // the tabs, the folder then starts on the new tab; only a tab the user picks animates.
        key(tabs) {
            HSTabsFolder(
                tabs = tabs.map {
                    HSFolderTab(
                        title = stringResource(it.title),
                        modifier = Modifier.testTag(TestTags.enterAddressTab(it.tag)),
                    )
                },
                selectedIndex = tabs.indexOf(selectedTab),
                onSelect = { chosenTab = tabs[it] },
            )
            HSTabsFolderContent(
                selectedTab = selectedTab,
                modifier = Modifier.fillMaxWidth(),
            ) { tab ->
                val items = if (tab == SuggestionsTab.Wallets) wallets else contacts
                if (items.isEmpty()) {
                    NoSavedAddresses(onAddContact)
                } else {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        items.forEachIndexed { index, item ->
                            SuggestionCell(
                                item = item,
                                icon = tab.icon,
                                onClick = { onClick(item.address) },
                                modifier = Modifier.testTag(
                                    when (tab) {
                                        SuggestionsTab.Wallets -> TestTags.enterAddressWallet(index)
                                        SuggestionsTab.Contacts -> TestTags.enterAddressContact(index)
                                    }
                                ),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SuggestionCell(
    item: SContact,
    icon: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BoxBordered(bottom = true) {
        CellPrimary(
            modifier = modifier,
            left = {
                Icon(
                    modifier = Modifier.size(32.dp),
                    painter = painterResource(icon),
                    contentDescription = null,
                    tint = ComposeAppTheme.colors.grey,
                )
            },
            middle = {
                CellMiddleInfo(
                    title = item.name.hs,
                    subtitle = item.address.shortenedAddress().hs,
                )
            },
            onClick = onClick,
        )
    }
}

@Composable
private fun NoSavedAddresses(onAddContact: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 24.dp),
        contentAlignment = Alignment.Center,
    ) {
        HSErrorMessage(
            icon = painterResource(DesignR.drawable.user_24),
            subtitle = stringResource(R.string.Send_Address_NoSavedAddresses),
        ) {
            HSButton(
                modifier = Modifier.testTag(TestTags.ENTER_ADDRESS_ADD_CONTACT),
                variant = ButtonVariant.Secondary,
                style = ButtonStyle.Transparent,
                size = ButtonSize.Small,
                title = stringResource(R.string.Button_Add),
                icon = painterResource(DesignR.drawable.plus_24),
                onClick = onAddContact,
            )
        }
    }
}

@Composable
private fun AddressCheck(
    checkResults: Map<AddressCheckType, AddressCheckData>,
    onClick: (type: AddressCheckType) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(ComposeAppTheme.colors.lawrence)
    ) {
        if (checkResults.isNotEmpty()) {
            AddressCheckResults(checkResults, onClick)
        }
    }
}

@Composable
private fun ColumnScope.AddressCheckResults(
    checkResults: Map<AddressCheckType, AddressCheckData>,
    onClick: (type: AddressCheckType) -> Unit,
) {
    Row(
        modifier = Modifier
            .padding(horizontal = 16.dp)
            .padding(start = 16.dp, top = 24.dp, end = 16.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            modifier = Modifier.size(20.dp),
            painter = painterResource(R.drawable.defense_gradient_filled_24),
            contentDescription = null,
            tint = Color.Unspecified,
        )
        Text(
            modifier = Modifier.padding(start = 8.dp),
            text = stringResource(R.string.Premium_UpgradeFeature_SecureSend),
            color = ComposeAppTheme.colors.leah,
            style = ComposeAppTheme.typography.subheadSB,
        )
    }
    Column(
        modifier = Modifier
            .padding(horizontal = 16.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .border(1.dp, ComposeAppTheme.colors.blade, RoundedCornerShape(16.dp))
    ) {
        checkResults.entries.forEachIndexed { index, (addressCheckType, checkData) ->
            CheckCell(
                title = stringResource(addressCheckType.title),
                checkType = addressCheckType,
                inProgress = checkData.inProgress,
                disabled = checkData.disabled,
                showDivider = index != 0,
                checkResult = checkData.checkResult,
                onClick
            )
        }
    }

    VSpacer(24.dp)
    checkResults.forEach { (addressCheckType, addressCheckData) ->
        if (addressCheckData.checkResult == AddressCheckResult.Detected) {
            AlertCard(
                modifier = Modifier
                    .padding(horizontal = 16.dp)
                    .fillMaxWidth(),
                format = AlertFormat.Structured,
                type = AlertType.Critical,
                titleCustom = stringResource(addressCheckType.detectedErrorTitle),
                text = stringResource(addressCheckType.detectedErrorDescription),
            )
            VSpacer(16.dp)
        }
    }
}

// Null means no user-facing text: the generic invalid-address description is shown
// instead of a raw parser exception message
@Composable
private fun Throwable.getErrorMessage() = when (this) {
    is NoTrustlineError -> {
        stringResource(R.string.Swap_RecipientAddress_NoTrustline, code)
    }

    // our own validation errors carry a translated, user-facing message
    // (transparent-Zcash-only, missing trustline, send-to-self)
    is AddressValidationError.InvalidAddress,
    is AddressValidationError.SendToSelfForbidden -> message

    else -> null
}

@Composable
private fun CheckCell(
    title: String,
    checkType: AddressCheckType,
    inProgress: Boolean,
    disabled: Boolean,
    showDivider: Boolean,
    checkResult: AddressCheckResult,
    onClick: (type: AddressCheckType) -> Unit
) {
    BoxBordered(
        top = showDivider
    ) {
        CellPrimary(
            modifier = Modifier
                .heightIn(min = 64.dp)
                .testTag(TestTags.enterAddressCheck(checkType.name)),
            middle = {
                CellMiddleInfo(
                    subtitle = title.hs
                )
            },
            right = {
                when {
                    disabled -> CheckDisabled()
                    else -> CheckValue(inProgress, checkResult)
                }
            },
            onClick = { onClick(checkType) }
        )
    }
}

@Composable
private fun CheckDisabled() {
    CellRightInfo(
        titleSubheadSb = stringResource(R.string.SecureSend_Config_Disabled).hs(color = ComposeAppTheme.colors.leah)
    )
}

@Composable
private fun CheckValue(
    inProgress: Boolean,
    checkResult: AddressCheckResult,
) {
    if (inProgress) {
        HSLoader(size = 20.dp)
    } else {
        val color = when (checkResult) {
            AddressCheckResult.Clear -> ComposeAppTheme.colors.remus
            AddressCheckResult.Detected -> ComposeAppTheme.colors.lucian
            else -> ComposeAppTheme.colors.grey
        }
        val text = when (checkResult) {
            AddressCheckResult.Clear ->
                stringResource(checkResult.title)
            AddressCheckResult.Detected ->
                stringResource(checkResult.title)
            else ->
                stringResource(R.string.NotAvailable)
        }

        CellRightInfo(
            titleSubheadSb = text.hs(color = color)
        )
    }
}

data class SContact(
    val name: String,
    val address: String
)

// Replaces tonkeeper's shortAddress extension: first and last 4 chars with an ellipsis.
private fun String.shortenedAddress(): String =
    if (length > 8) "${take(4)}…${takeLast(4)}" else this
