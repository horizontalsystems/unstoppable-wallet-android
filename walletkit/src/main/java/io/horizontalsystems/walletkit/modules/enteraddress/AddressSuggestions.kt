package io.horizontalsystems.walletkit.modules.enteraddress

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.horizontalsystems.designkit.components.ButtonSize
import io.horizontalsystems.designkit.components.ButtonStyle
import io.horizontalsystems.designkit.components.ButtonVariant
import io.horizontalsystems.designkit.components.HSButton
import io.horizontalsystems.designkit.components.HSErrorMessage
import io.horizontalsystems.designkit.components.HSFolderTab
import io.horizontalsystems.designkit.components.HSTabsFolder
import io.horizontalsystems.designkit.components.HSTabsFolderContent
import io.horizontalsystems.designkit.theme.ComposeAppTheme
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.uiv3.TestTags
import io.horizontalsystems.walletkit.uiv3.components.BoxBordered
import io.horizontalsystems.walletkit.uiv3.components.cell.CellPrimary
import io.horizontalsystems.designkit.R as DesignR

private enum class SuggestionsTab(val title: Int, val tag: String) {
    Recents(R.string.Send_Address_Recents, "recents"),
    Contacts(R.string.Contacts, "contacts"),
    Wallets(R.string.ManageAccount_Wallets, "wallets"),
}

/**
 * The addresses to pick from, shown while there is no valid address in the input. Contacts
 * is always there; Recents and Wallets exist only when they have an address to offer. The
 * first tab is the one the screen opens on.
 */
@Composable
internal fun AddressSuggestions(
    recents: List<RecentSuggestion>,
    wallets: List<SContact>,
    contacts: List<SContact>,
    onAddContact: () -> Unit,
    onClick: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tabs = SuggestionsTab.entries.filter {
        when (it) {
            SuggestionsTab.Recents -> recents.isNotEmpty()
            SuggestionsTab.Contacts -> true
            SuggestionsTab.Wallets -> wallets.isNotEmpty()
        }
    }
    var chosenTab by rememberSaveable { mutableStateOf<SuggestionsTab?>(null) }
    val selectedTab = chosenTab?.takeIf { it in tabs } ?: tabs.first()

    LastFillsColumn(modifier = modifier) {
        // The wallets arrive after the first frame and bring their tab with them. Keyed by
        // the tabs, the folder is then drawn anew; only a tab the user picks animates.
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
                SuggestionRows(tab, recents, contacts, wallets, onAddContact, onClick)
            }
        }
    }
}

@Composable
private fun SuggestionRows(
    tab: SuggestionsTab,
    recents: List<RecentSuggestion>,
    contacts: List<SContact>,
    wallets: List<SContact>,
    onAddContact: () -> Unit,
    onClick: (String) -> Unit,
) {
    when (tab) {
        SuggestionsTab.Recents -> Column(modifier = Modifier.fillMaxWidth()) {
            recents.forEachIndexed { index, item ->
                SuggestionCell(
                    name = item.owner?.name,
                    address = item.address,
                    icon = item.owner?.type?.icon,
                    onClick = { onClick(item.address) },
                    modifier = Modifier.testTag(TestTags.enterAddressRecent(index)),
                )
            }
        }

        SuggestionsTab.Contacts -> if (contacts.isEmpty()) {
            NoSavedAddresses(onAddContact)
        } else {
            Column(modifier = Modifier.fillMaxWidth()) {
                contacts.forEachIndexed { index, item ->
                    SuggestionCell(
                        name = item.name,
                        address = item.address,
                        icon = AddressOwner.Type.Contact.icon,
                        onClick = { onClick(item.address) },
                        modifier = Modifier.testTag(TestTags.enterAddressContact(index)),
                    )
                }
            }
        }

        SuggestionsTab.Wallets -> Column(modifier = Modifier.fillMaxWidth()) {
            wallets.forEachIndexed { index, item ->
                SuggestionCell(
                    name = item.name,
                    address = item.address,
                    icon = AddressOwner.Type.Wallet.icon,
                    onClick = { onClick(item.address) },
                    modifier = Modifier.testTag(TestTags.enterAddressWallet(index)),
                )
            }
        }
    }
}

private val AddressOwner.Type.icon: Int
    get() = when (this) {
        AddressOwner.Type.Contact -> DesignR.drawable.user_filled_24
        AddressOwner.Type.Wallet -> DesignR.drawable.wallet_filled_24
    }

/**
 * An address under the [name] of its contact or wallet. An address nobody owns has no
 * [name] and no [icon]: it is written out in full instead.
 */
@Composable
private fun SuggestionCell(
    name: String?,
    address: String,
    icon: Int?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BoxBordered(bottom = true) {
        CellPrimary(
            modifier = modifier,
            left = {
                if (icon != null) {
                    Icon(
                        modifier = Modifier.size(32.dp),
                        painter = painterResource(icon),
                        contentDescription = null,
                        tint = ComposeAppTheme.colors.grey,
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .background(ComposeAppTheme.colors.blade, CircleShape)
                    )
                }
            },
            middle = {
                Column {
                    Text(
                        text = name ?: address,
                        style = ComposeAppTheme.typography.headline2,
                        color = ComposeAppTheme.colors.leah,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (name != null) {
                        Text(
                            text = address.shortenedAddress(),
                            style = ComposeAppTheme.typography.subhead,
                            color = ComposeAppTheme.colors.grey,
                        )
                    }
                }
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

// Replaces tonkeeper's shortAddress extension: first and last 4 chars with an ellipsis.
private fun String.shortenedAddress(): String =
    if (length > 8) "${take(4)}…${takeLast(4)}" else this
