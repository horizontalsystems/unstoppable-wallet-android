package io.horizontalsystems.walletkit.modules.enteraddress

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Icon
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import io.horizontalsystems.designkit.components.HSButton
import io.horizontalsystems.designkit.components.InputState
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
import io.horizontalsystems.walletkit.ui.compose.components.FormsInputAddress
import io.horizontalsystems.walletkit.ui.compose.components.subhead2_grey
import io.horizontalsystems.walletkit.uiv3.TestTags
import io.horizontalsystems.walletkit.uiv3.components.HSScaffold
import io.horizontalsystems.walletkit.uiv3.components.bottombars.ButtonsGroupVertical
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
    // a swap provider pays the recipient, not this wallet
    paidByProvider: Boolean = allowOwnAddress,
    backIcon: Int? = null,
    onResult: (address: Address?, risky: Boolean, owner: AddressOwner?) -> Unit
) {
    val viewModel = viewModel<EnterAddressViewModel>(
        factory = EnterAddressViewModel.Factory(
            token = token,
            address = initialAddress,
            allowNull = allowNull,
            allowOwnAddress = allowOwnAddress,
            zcashTransparentOnly = zcashTransparentOnly,
            paidByProvider = paidByProvider,
        )
    )
    val paymentAddressViewModel = viewModel<AddressParserViewModel>(
        factory = AddressParserModule.Factory(token = token, prefilledAmount = null)
    )

    val uiState = viewModel.uiState
    // A flagged address is valid: its frame turns red too, but it has no error under it
    val invalid = uiState.inputState is DataState.Error && !uiState.risky
    val phishingCheck = uiState.phishingCheck

    val currentOnResult by rememberUpdatedState(onResult)
    LaunchedEffect(uiState.picked) {
        uiState.picked?.let {
            viewModel.onPickedAddressHandled()
            currentOnResult(it.address, false, it.owner)
        }
    }

    HSScaffold(
        title = title,
        onBack = navigation::removeLastOrNull,
        backIcon = backIcon
    ) {
        Column {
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
                                .padding(start = 16.dp, top = 16.dp, end = 16.dp)
                                .testTag(TestTags.ENTER_ADDRESS_INPUT),
                            value = uiState.value,
                            hint = stringResource(id = R.string.Send_Hint_Address),
                            state = inputFrameState(invalid, uiState.risky, phishingCheck),
                            status = phishingCheck?.let { { PhishingCheckStatus(it) } },
                            textPreprocessor = paymentAddressViewModel,
                        ) {
                            viewModel.onEnterAddress(it)
                        }
                        InputError(if (invalid) uiState.errorDescription() else null)
                    }

                    AddressSuggestions(
                        recents = uiState.recents,
                        wallets = uiState.wallets,
                        contacts = uiState.contacts,
                        onAddContact = {
                            navigation.slideFromRight(ContactPage(null, null, token.blockchainType))
                        },
                        onClick = viewModel::onPickAddress,
                    )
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

                            uiState.value.isBlank() -> buttonTitleEmpty ?: buttonTitle
                            else -> buttonTitle
                        },
                        onClick = {
                            onResult.invoke(uiState.address, uiState.risky, uiState.owner)
                        },
                        enabled = uiState.canBeSendToAddress
                    )
                }
            }
        }
    }
}

/** The frame of the input: red for a wrong or flagged address, green for a cleared one. */
internal fun inputFrameState(invalid: Boolean, risky: Boolean, phishingCheck: AddressCheckData?): InputState = when {
    invalid || risky -> InputState.Error
    phishingCheck != null && !phishingCheck.inProgress &&
        phishingCheck.checkResult == AddressCheckResult.Clear -> InputState.Success

    else -> InputState.Default
}

@Composable
private fun EnterAddressUiState.errorDescription(): String? =
    if (addressValidationError != null) {
        addressValidationError.getErrorMessage() ?: stringResource(R.string.Send_Address_Error_InvalidAddress)
    } else {
        inputState?.errorOrNull?.localizedMessage
    }

/**
 * The error of the input. It keeps the room of one line while there is none, so the tabs
 * under it stay where they are when a one-line error comes and goes; a longer error moves
 * them down.
 */
@Composable
private fun InputError(text: String?) {
    Text(
        modifier = Modifier
            .padding(start = 32.dp, top = 8.dp, end = 32.dp, bottom = 8.dp)
            .then(if (text != null) Modifier.testTag(TestTags.ENTER_ADDRESS_ERROR) else Modifier),
        // An empty line holds the room of the error while there is none
        text = text.orEmpty(),
        color = ComposeAppTheme.colors.lucian,
        style = ComposeAppTheme.typography.caption,
    )
}

/** What the Phishing Check says about the entered address, inside the input. */
@Composable
private fun PhishingCheckStatus(check: AddressCheckData) {
    val (text, color) = when {
        check.inProgress ->
            stringResource(R.string.Send_Address_PhishingCheckInProgress) to ComposeAppTheme.colors.andy

        check.checkResult == AddressCheckResult.Clear ->
            stringResource(R.string.Send_Address_NoPhishingDetected) to ComposeAppTheme.colors.remus

        check.checkResult == AddressCheckResult.Detected ->
            stringResource(R.string.Send_Address_ErrorMessage_PhishingDetected) to ComposeAppTheme.colors.lucian

        // The lookup failed, so the address is neither cleared nor flagged
        else -> stringResource(R.string.NotAvailable).uppercase() to ComposeAppTheme.colors.andy
    }

    Row(
        modifier = Modifier.testTag(TestTags.enterAddressCheck(AddressCheckType.Phishing.name)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            modifier = Modifier.size(20.dp),
            painter = painterResource(DesignR.drawable.defense_filled_24),
            contentDescription = null,
            tint = ComposeAppTheme.colors.orange,
        )
        Text(
            modifier = Modifier.padding(start = 8.dp),
            text = text,
            color = color,
            style = ComposeAppTheme.typography.subhead,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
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

data class SContact(
    val name: String,
    val address: String
)
