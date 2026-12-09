package io.horizontalsystems.walletkit.modules.coin.detectors

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import io.horizontalsystems.designkit.theme.ComposeAppTheme
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.modules.coin.detectors.DetectorsModule.DetectorsTab
import io.horizontalsystems.walletkit.modules.nav3.HSNavigation
import io.horizontalsystems.walletkit.modules.nav3.HSPage
import io.horizontalsystems.walletkit.ui.compose.components.HSpacer
import io.horizontalsystems.walletkit.ui.compose.components.HsDivider
import io.horizontalsystems.walletkit.ui.compose.components.InfoText
import io.horizontalsystems.walletkit.ui.compose.components.RowUniversal
import io.horizontalsystems.walletkit.ui.compose.components.VSpacer
import io.horizontalsystems.walletkit.ui.compose.components.headline2_leah
import io.horizontalsystems.walletkit.ui.compose.components.subhead1_grey
import io.horizontalsystems.walletkit.ui.compose.components.subhead2_grey
import io.horizontalsystems.walletkit.ui.compose.components.subhead2_leah
import io.horizontalsystems.walletkit.uiv3.components.HSScaffold
import kotlinx.serialization.Serializable
import io.horizontalsystems.designkit.components.HSFolderTab
import io.horizontalsystems.designkit.components.HSTabsFolder
import io.horizontalsystems.designkit.components.HSTabsFolderContent
import io.horizontalsystems.walletkit.uiv3.TestTags
import androidx.compose.ui.platform.testTag
import androidx.compose.runtime.saveable.rememberSaveableStateHolder

@Serializable
data class DetectorsPage(val input: Input) : HSPage(accessibleWhileLocked = true) {

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        val viewModel = viewModel<DetectorsViewModel>(
            factory = DetectorsModule.Factory(input.title, input.issues)
        )
        DetectorsScreen(
            viewModel = viewModel,
            onBackClick = {
                navigation.removeLastOrNull()
            },
        )
    }

    @Serializable
    data class Input(val title: String, val issues: List<IssueParcelable>)

}

@Composable
private fun DetectorsScreen(
    viewModel: DetectorsViewModel,
    onBackClick: () -> Unit,
) {

    val uiState = viewModel.uiState

    HSScaffold(
        title = uiState.title,
        onBack = onBackClick,
    ) {
        Column(Modifier.fillMaxSize()) {
            val tabs = DetectorsTab.values()
            var selectedTab by remember { mutableStateOf(DetectorsTab.Token) }
            HSTabsFolder(
                tabs = tabs.map {
                    HSFolderTab(stringResource(id = it.titleResId), Modifier.testTag(it.testTag))
                },
                selectedIndex = selectedTab.ordinal,
                onSelect = { selectedTab = tabs[it] },
            )

            // Each list finds its scroll position again when its tab comes back.
            val tabStates = rememberSaveableStateHolder()
            HSTabsFolderContent(
                selectedTab = selectedTab,
                modifier = Modifier.fillMaxSize(),
            ) { tab ->
                tabStates.SaveableStateProvider(tab) {
                    when (tab) {
                        DetectorsTab.Token -> IssueList(uiState.coreIssues) { id ->
                            viewModel.toggleExpandCore(id)
                        }

                        DetectorsTab.General -> IssueList(uiState.generalIssues) { id ->
                            viewModel.toggleExpandGeneral(id)
                        }
                    }
                }
            }
        }
    }
}

private val DetectorsTab.testTag: String
    get() = when (this) {
        DetectorsTab.Token -> TestTags.DETECTORS_TAB_TOKEN
        DetectorsTab.General -> TestTags.DETECTORS_TAB_GENERAL
    }

@Composable
fun IssueList(
    issues: List<DetectorsModule.IssueViewItem>,
    toggleExpand: (Int) -> Unit = {}
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
    ) {
        item {
            VSpacer(12.dp)
        }
        itemsIndexed(issues) { index, issue ->
            if (index > 0) {
                HsDivider()
            }
            DetectorCell(
                issueViewItem = issue,
            ) {
                toggleExpand(it)
            }
        }
    }
}

@Composable
fun DetectorCell(
    issueViewItem: DetectorsModule.IssueViewItem,
    toggleExpand: (Int) -> Unit
) {
    val issue = issueViewItem.issue
    val issues = issue.issues ?: emptyList()
    var iconResource = R.drawable.done_e_filled_24
    var iconTint = ComposeAppTheme.colors.leah

    issues.firstOrNull()?.let {
        when (it.impact) {
            "Critical" -> {
                iconResource = R.drawable.warning_24
                iconTint = ComposeAppTheme.colors.lucian
            }

            "High" -> {
                iconResource = R.drawable.warning_24
                iconTint = ComposeAppTheme.colors.jacob
            }

            "Low" -> {
                iconResource = R.drawable.warning_24
                iconTint = ComposeAppTheme.colors.remus
            }

            "Informational",
            "Optimization" -> {
                if (issues.isNotEmpty()) {
                    iconResource = R.drawable.warning_24
                    iconTint = ComposeAppTheme.colors.laguna
                }
            }

            else -> {}
        }
    }

    Column(
        modifier = Modifier.clickable(
            interactionSource = remember { MutableInteractionSource() },
            indication = null
        ) {
            toggleExpand.invoke(issueViewItem.id)
        }
    ) {
        RowUniversal(
            modifier = Modifier
                .fillMaxWidth()
                .background(ComposeAppTheme.colors.lawrence)
                .padding(horizontal = 16.dp),
        ) {
            Icon(
                modifier = Modifier.size(24.dp),
                painter = painterResource(iconResource),
                contentDescription = null,
                tint = iconTint
            )
            HSpacer(width = 16.dp)
            if (issue.title != null) {
                Column(modifier = Modifier.weight(1f)) {
                    headline2_leah(
                        text = issue.title,
                    )
                    VSpacer(1.dp)
                    subhead2_grey(
                        text = issue.description,
                    )
                }
            } else {
                subhead2_leah(
                    text = issue.description,
                    modifier = Modifier.weight(1f)
                )
            }

            if (issues.isNotEmpty()) {
                val painter = if (issueViewItem.expanded) {
                    painterResource(R.drawable.arrow_b_up_24)
                } else {
                    painterResource(R.drawable.arrow_b_down_24)
                }

                HSpacer(width = 8.dp)
                subhead1_grey(
                    text = stringResource(
                        id = R.string.Detectors_IssuesCount,
                        issues.size
                    )
                )
                Icon(
                    modifier = Modifier.padding(start = 8.dp).size(20.dp),
                    painter = painter,
                    contentDescription = null,
                    tint = ComposeAppTheme.colors.grey
                )
            }
        }

        AnimatedVisibility(
            visible = issueViewItem.expanded,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically()
        ) {
            Column {
                issues.forEachIndexed { index, text ->
                    if (index > 0) {
                        HsDivider()
                    }
                    InfoText(
                        text = text.description,
                        paddingBottom = 32.dp
                    )
                }
            }
        }
    }
}
