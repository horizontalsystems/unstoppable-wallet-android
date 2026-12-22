package io.horizontalsystems.walletkit.modules.settings.privacy

import android.app.Activity
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import io.horizontalsystems.designkit.theme.ComposeAppTheme
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.core.stats.StatEvent
import io.horizontalsystems.walletkit.core.stats.StatPage
import io.horizontalsystems.walletkit.core.stats.stat
import io.horizontalsystems.walletkit.modules.main.MainModule
import io.horizontalsystems.walletkit.modules.nav3.HSNavigation
import io.horizontalsystems.walletkit.modules.nav3.HSPage
import io.horizontalsystems.walletkit.modules.settings.privacy.tor.SecurityTorSettingsModule
import io.horizontalsystems.walletkit.modules.settings.privacy.tor.SecurityTorSettingsViewModel
import io.horizontalsystems.walletkit.modules.settings.security.SecurityCenterCell
import io.horizontalsystems.walletkit.modules.settings.security.ui.TorBlock
import io.horizontalsystems.walletkit.ui.compose.components.HsSwitch
import io.horizontalsystems.walletkit.ui.compose.components.InfoText
import io.horizontalsystems.walletkit.ui.compose.components.TextImportantWarning
import io.horizontalsystems.walletkit.ui.compose.components.VSpacer
import io.horizontalsystems.walletkit.ui.compose.components.body_leah
import io.horizontalsystems.walletkit.ui.compose.components.cell.SectionUniversalLawrence
import io.horizontalsystems.walletkit.ui.helpers.LinkHelper
import io.horizontalsystems.walletkit.uiv3.TestTags
import io.horizontalsystems.walletkit.uiv3.components.HSScaffold
import kotlinx.serialization.Serializable

@Serializable
data object PrivacySettingsPage : HSPage() {

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        val torViewModel = viewModel<SecurityTorSettingsViewModel>(
            factory = SecurityTorSettingsModule.Factory()
        )

        val activity = LocalActivity.current
        PrivacyScreen(
            navigation = navigation,
            torViewModel = torViewModel,
            restartApp = { restartApp(activity) },
        )
    }

    private fun restartApp(activity: Activity?) {
        activity?.let { MainModule.restartProcess(it) }
    }
}

@Composable
fun PrivacyScreen(
    navigation: HSNavigation,
    torViewModel: SecurityTorSettingsViewModel,
    restartApp: () -> Unit = {},
) {
    val viewModel = viewModel<PrivacyViewModel>(factory = PrivacyViewModel.Factory())
    val uiState = viewModel.uiState
    val context = LocalContext.current

    if (torViewModel.restartApp) {
        LaunchedEffect(Unit) {
            restartApp()
            torViewModel.appRestarted()
        }
    }

    HSScaffold(
        title = stringResource(R.string.Settings_Privacy),
        onBack = navigation::removeLastOrNull,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
        ) {
            VSpacer(12.dp)
            TextImportantWarning(
                modifier = Modifier.padding(horizontal = 16.dp),
                text = stringResource(R.string.Privacy_Information),
            )

            VSpacer(height = 24.dp)
            SectionUniversalLawrence {
                ShareUiDataBlock(
                    checked = uiState.uiStatsEnabled,
                    onCheckedChange = {
                        viewModel.toggleUiStats(it)

                        stat(page = StatPage.Privacy, event = StatEvent.EnableUiStats(it))
                    },
                    switchModifier = Modifier.testTag(TestTags.PRIVACY_SHARE_UI_DATA),
                )
            }
            InfoText(
                text = stringResource(R.string.ShareUiDataDescription),
            )

            VSpacer(12.dp)
            SectionUniversalLawrence {
                TorBlock(torViewModel)
            }
            InfoText(
                text = stringResource(R.string.SettingsSecurity_TorConnectionDescription),
            )

            VSpacer(12.dp)
            SectionUniversalLawrence {
                NymVpnBlock(
                    onClick = {
                        LinkHelper.openLinkInAppBrowser(context, viewModel.nymVpnLink)
                    }
                )
            }
            InfoText(
                text = stringResource(R.string.NymVpn_Description),
            )
        }
    }
}

@Composable
fun ShareUiDataBlock(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    switchModifier: Modifier = Modifier,
) {
    SecurityCenterCell(
        modifier = modifier,
        start = {
            Icon(
                modifier = Modifier.size(24.dp),
                painter = painterResource(R.drawable.share_24),
                tint = ComposeAppTheme.colors.grey,
                contentDescription = null,
            )
        },
        center = {
            body_leah(
                text = stringResource(R.string.ShareUiData),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        end = {
            HsSwitch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                modifier = switchModifier,
            )
        },
        onClick = { onCheckedChange.invoke(!checked) }
    )
}

@Composable
fun NymVpnBlock(
    onClick: () -> Unit,
) {
    SecurityCenterCell(
        start = {
            Icon(
                modifier = Modifier.size(24.dp),
                painter = painterResource(R.drawable.icon_nym_vpn_24),
                tint = ComposeAppTheme.colors.grey,
                contentDescription = null,
            )
        },
        center = {
            body_leah(
                text = stringResource(R.string.NymVpn_GetNymVpn),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        end = {
            Icon(
                modifier = Modifier.size(20.dp),
                painter = painterResource(R.drawable.arrow_b_right_24),
                tint = ComposeAppTheme.colors.grey,
                contentDescription = null,
            )
        },
        onClick = onClick
    )
}