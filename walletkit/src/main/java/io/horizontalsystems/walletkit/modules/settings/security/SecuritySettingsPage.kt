package io.horizontalsystems.walletkit.modules.settings.security

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import io.horizontalsystems.designkit.components.ButtonSize
import io.horizontalsystems.designkit.components.ButtonStyle
import io.horizontalsystems.designkit.components.ButtonVariant
import io.horizontalsystems.designkit.components.HSButton
import io.horizontalsystems.designkit.components.HSDropdownButton
import io.horizontalsystems.designkit.components.HSIconButton
import io.horizontalsystems.designkit.theme.ComposeAppTheme
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.helpers.HudHelper
import io.horizontalsystems.walletkit.modules.nav3.HSNavigation
import io.horizontalsystems.walletkit.modules.nav3.HSPage
import io.horizontalsystems.walletkit.modules.pin.DisableDuressPinSheet
import io.horizontalsystems.walletkit.modules.pin.EditDuressPinPage
import io.horizontalsystems.walletkit.modules.pin.SetDuressPinIntroPage
import io.horizontalsystems.walletkit.modules.settings.security.autolock.AutoLockInterval
import io.horizontalsystems.walletkit.modules.settings.security.passcode.SecurityPasscodeSettingsModule
import io.horizontalsystems.walletkit.modules.settings.security.passcode.SecuritySettingsViewModel
import io.horizontalsystems.walletkit.modules.settings.security.ui.PasscodeBlock
import io.horizontalsystems.walletkit.modules.usersubscription.BuySubscriptionModel.descriptionStringRes
import io.horizontalsystems.walletkit.modules.usersubscription.BuySubscriptionModel.titleStringRes
import io.horizontalsystems.walletkit.ui.compose.components.HsDivider
import io.horizontalsystems.walletkit.ui.compose.components.RowUniversal
import io.horizontalsystems.walletkit.ui.compose.components.VSpacer
import io.horizontalsystems.walletkit.ui.compose.components.cell.SectionUniversalLawrence
import io.horizontalsystems.walletkit.uiv3.TestTags
import io.horizontalsystems.walletkit.uiv3.components.BoxBordered
import io.horizontalsystems.walletkit.uiv3.components.HSScaffold
import io.horizontalsystems.walletkit.uiv3.components.cell.CellMiddleInfo
import io.horizontalsystems.walletkit.uiv3.components.cell.CellPrimary
import io.horizontalsystems.walletkit.uiv3.components.cell.CellRightControlsSwitcher
import io.horizontalsystems.walletkit.uiv3.components.cell.hs
import io.horizontalsystems.walletkit.uiv3.components.menu.MenuGroup
import io.horizontalsystems.walletkit.uiv3.components.menu.MenuItemX
import io.horizontalsystems.walletkit.uiv3.components.section.SectionHeader
import io.horizontalsystems.subscriptions.core.IPaidAction
import io.horizontalsystems.subscriptions.core.ScamProtection
import io.horizontalsystems.subscriptions.core.SecureSend
import io.horizontalsystems.subscriptions.core.SwapProtection
import kotlinx.serialization.Serializable

@Serializable
data object SecuritySettingsPage : HSPage() {

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        SecurityCenterScreen(
            securitySettingsViewModel = viewModel(factory = SecurityPasscodeSettingsModule.Factory()),
            navigation = navigation,
        )
    }

}

@Composable
private fun SecurityCenterScreen(
    securitySettingsViewModel: SecuritySettingsViewModel,
    navigation: HSNavigation,
) {
    LifecycleEventEffect(event = Lifecycle.Event.ON_RESUME) {
        securitySettingsViewModel.update()
    }

    val uiState = securitySettingsViewModel.uiState
    val view = LocalView.current
    var showAutoLockMenu by rememberSaveable { mutableStateOf(false) }

    if (showAutoLockMenu) {
        MenuGroup(
            title = stringResource(R.string.Settings_AutoLock),
            items = AutoLockInterval.entries.map {
                MenuItemX(
                    title = stringResource(it.title),
                    selected = it == uiState.autoLockInterval,
                    item = it,
                    testTag = TestTags.autolockInterval(it.raw),
                )
            },
            onDismissRequest = { showAutoLockMenu = false },
            onSelectItem = securitySettingsViewModel::setAutoLockInterval,
        )
    }

    HSScaffold(
        title = stringResource(R.string.Settings_SecurityCenter),
        onBack = navigation::removeLastOrNull,
    ) {
        Column(
            Modifier.verticalScroll(rememberScrollState())
        ) {
            VSpacer(12.dp)
            PasscodeBlock(
                securitySettingsViewModel,
                navigation
            )

            VSpacer(16.dp)
            Column(
                modifier = Modifier
                    .padding(horizontal = 16.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(ComposeAppTheme.colors.lawrence)
            ) {
                if (uiState.pinEnabled) {
                    CellPrimary(
                        modifier = Modifier.testTag(TestTags.SECURITY_AUTOLOCK),
                        middle = {
                            CellMiddleInfo(
                                title = stringResource(R.string.Settings_AutoLock).hs,
                                subtitle = stringResource(R.string.Settings_AutoLock_Description).hs
                            )
                        },
                        right = {
                            HSDropdownButton(
                                modifier = Modifier.testTag(TestTags.SECURITY_AUTOLOCK_VALUE),
                                variant = ButtonVariant.Secondary,
                                style = ButtonStyle.Transparent,
                                title = stringResource(uiState.autoLockInterval.title),
                                onClick = { showAutoLockMenu = true },
                            )
                        },
                        onClick = { showAutoLockMenu = true }
                    )
                    HsDivider()
                }
                CellPrimary(
                    middle = {
                        CellMiddleInfo(
                            title = stringResource(id = R.string.Appearance_BalanceAutoHide).hs,
                            subtitle = stringResource(R.string.Appearance_BalanceAutoHide_Description).hs
                        )
                    },
                    right = {
                        CellRightControlsSwitcher(
                            modifier = Modifier.testTag(TestTags.SECURITY_BALANCE_AUTO_HIDE),
                            checked = uiState.balanceAutoHideEnabled,
                            onCheckedChange = {
                                securitySettingsViewModel.onSetBalanceAutoHidden(it)
                            }
                        )
                    },
                )
                HsDivider()
                CellPrimary(
                    middle = {
                        CellMiddleInfo(
                            title = stringResource(id = R.string.SettingsSecurity_HideSuspiciousTxs).hs,
                            subtitle = stringResource(R.string.SettingsSecurity_HideSuspiciousTxs_Description).hs
                        )
                    },
                    right = {
                        CellRightControlsSwitcher(
                            checked = uiState.hideSuspiciousTxs,
                            onCheckedChange = {
                                securitySettingsViewModel.hideSuspiciousTxs(it)
                            }
                        )
                    },
                )
            }

            SectionHeader(
                modifier = Modifier.padding(horizontal = 16.dp),
                title = stringResource(R.string.Premium_DefenseSystem),
                icon = R.drawable.defense_filled_24,
                iconTint = ComposeAppTheme.colors.orange,
            )

            SectionUniversalLawrence {
                uiState.defenseSystemActions.forEachIndexed { i, defenseAction ->
                    val action = defenseAction.action
                    BoxBordered(top = i != 0) {
                        CellPrimary(
                            middle = {
                                CellMiddleInfo(
                                    title = stringResource(action.titleStringRes).hs,
                                    subtitle = stringResource(action.descriptionStringRes).hs
                                )
                            },
                            right = {
                                CellRightControlsSwitcher(
                                    modifier = Modifier.testTag(action.testTag),
                                    checked = defenseAction.enabled,
                                ) {
                                    securitySettingsViewModel.setActionEnabled(action, it)
                                }
                            },
                        )
                    }
                }

                val openDuressPin = {
                    if (uiState.duressPinEnabled) {
                        navigation.slideFromRight(EditDuressPinPage)
                    } else {
                        navigation.slideFromRight(SetDuressPinIntroPage())
                    }
                }

                // The passcode has just been created here, so the page does not ask for it.
                val setDuressPinFlow = navigation.ensurePinSet(R.string.PinSet_ForDuress) {
                    navigation.slideFromRight(SetDuressPinIntroPage(skipAuthorization = true))
                }

                val disableDuressPin = navigation.authorizedAction {
                    securitySettingsViewModel.disableDuressPin()
                    HudHelper.showSuccessMessage(view, R.string.Hud_Text_Disabled)
                }

                val confirmDisableDuressPin =
                    navigation.slideFromBottomForResult<DisableDuressPinSheet.Result>(
                        { DisableDuressPinSheet }
                    ) { result ->
                        if (result.confirmed) {
                            disableDuressPin()
                        }
                    }

                BoxBordered(top = uiState.defenseSystemActions.isNotEmpty()) {
                    CellPrimary(
                        middle = {
                            CellMiddleInfo(
                                title = stringResource(R.string.Premium_UpgradeFeature_RobberyProtection).hs,
                                subtitle = stringResource(R.string.Premium_UpgradeFeature_RobberyProtection_Description).hs
                            )
                        },
                        right = {
                            val onClick = {
                                if (uiState.pinEnabled) {
                                    openDuressPin()
                                } else {
                                    setDuressPinFlow()
                                }
                            }

                            if (uiState.duressPinEnabled) {
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    HSIconButton(
                                        variant = ButtonVariant.Secondary,
                                        style = ButtonStyle.Solid,
                                        size = ButtonSize.Small,
                                        icon = painterResource(R.drawable.pen_24),
                                        modifier = Modifier.testTag(TestTags.SECURITY_ROBBERY_PROTECTION_EDIT),
                                        contentDescription = stringResource(R.string.EditDuressPin_Title),
                                        onClick = onClick
                                    )

                                    HSIconButton(
                                        variant = ButtonVariant.Secondary,
                                        style = ButtonStyle.Solid,
                                        size = ButtonSize.Small,
                                        icon = painterResource(R.drawable.trash_24),
                                        modifier = Modifier.testTag(TestTags.SECURITY_ROBBERY_PROTECTION_DISABLE),
                                        contentDescription = stringResource(R.string.Button_Delete),
                                        onClick = confirmDisableDuressPin
                                    )
                                }
                            } else {
                                HSButton(
                                    modifier = Modifier.testTag(TestTags.SECURITY_ROBBERY_PROTECTION_ADD),
                                    variant = ButtonVariant.Secondary,
                                    style = ButtonStyle.Solid,
                                    size = ButtonSize.Small,
                                    title = stringResource(R.string.Button_Add),
                                    onClick = onClick
                                )
                            }
                        }
                    )
                }
            }

            VSpacer(height = 32.dp)
        }
    }
}

private val IPaidAction.testTag: String
    get() = when (this) {
        SecureSend -> TestTags.SECURITY_SECURE_SEND
        ScamProtection -> TestTags.SECURITY_SCAM_PROTECTION
        SwapProtection -> TestTags.SECURITY_SWAP_PROTECTION
        else -> throw IllegalArgumentException("Not a Defense System switch")
    }

@Composable
fun SecurityCenterCell(
    start: @Composable RowScope.() -> Unit,
    center: @Composable RowScope.() -> Unit,
    modifier: Modifier = Modifier,
    end: @Composable() (RowScope.() -> Unit)? = null,
    onClick: (() -> Unit)? = null,
) {
    RowUniversal(
        modifier = modifier
            .padding(horizontal = 16.dp)
            .height(48.dp),
        verticalPadding = 0.dp,
        onClick = onClick
    ) {
        start.invoke(this)
        Spacer(Modifier.width(16.dp))
        center.invoke(this)
        end?.let {
            Spacer(
                Modifier
                    .defaultMinSize(minWidth = 8.dp)
                    .weight(1f)
            )
            end.invoke(this)
        }
    }
}