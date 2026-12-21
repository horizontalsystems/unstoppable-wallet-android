package io.horizontalsystems.walletkit.modules.prepaidlinks

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.horizontalsystems.designkit.components.HSCellButton
import io.horizontalsystems.designkit.theme.ComposeAppTheme
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.modules.nav3.HSNavigation
import io.horizontalsystems.walletkit.modules.nav3.HSPage
import io.horizontalsystems.walletkit.ui.compose.components.VSpacer
import io.horizontalsystems.walletkit.uiv3.TestTags
import io.horizontalsystems.walletkit.uiv3.components.HSScaffold
import io.horizontalsystems.walletkit.uiv3.components.HSSwipeToReveal
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

/** Archived links: each still opens and can still be redeemed, and a swipe moves it back to the list. */
@Serializable
data object PrepaidLinkArchivePage : HSPage() {

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        var records by remember { mutableStateOf<List<PrepaidLinkRecord>?>(null) }
        val version by PrepaidLinkStore.instance.version.collectAsState()
        LaunchedEffect(version) {
            records = withContext(Dispatchers.IO) { PrepaidLinkStore.instance.visibleLinks().filter { it.archived } }
        }
        val scope = rememberCoroutineScope()
        val unarchive = PrepaidLinkRowAction(R.drawable.box_24, stringResource(R.string.PrepaidLinks_Unarchive)) {
            scope.launch { setArchived(it.id, false) }
        }
        HSScaffold(title = stringResource(R.string.PrepaidLinks_Archived), onBack = navigation::removeLastOrNull) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
            ) {
                VSpacer(16.dp)
                val archived = records
                when {
                    archived == null -> Unit
                    archived.isEmpty() -> Text(
                        text = stringResource(R.string.PrepaidLinks_ArchiveEmpty),
                        modifier = Modifier.padding(horizontal = 16.dp),
                        style = ComposeAppTheme.typography.subhead,
                        color = ComposeAppTheme.colors.grey,
                    )
                    else -> SwipeablePrepaidLinkList(archived, unarchive) {
                        navigation.slideFromRight(PrepaidLinkSharePage(it.id))
                    }
                }
                VSpacer(32.dp)
            }
        }
    }
}

/** The action a link row uncovers when swiped left, and runs on a full swipe. */
internal class PrepaidLinkRowAction(@param:DrawableRes val icon: Int, val label: String, val onClick: (PrepaidLinkRecord) -> Unit)

/** Link rows that swipe left to uncover [action], one row open at a time. */
@Composable
internal fun SwipeablePrepaidLinkList(
    records: List<PrepaidLinkRecord>,
    action: PrepaidLinkRowAction,
    background: Color = ComposeAppTheme.colors.tyler,
    onOpen: (PrepaidLinkRecord) -> Unit,
) {
    var openId by remember { mutableStateOf<String?>(null) }
    Column {
        records.forEach { record ->
            HSSwipeToReveal(
                revealed = openId == record.id,
                onReveal = { openId = record.id },
                onConceal = { if (openId == record.id) openId = null },
                onFullSwipe = { action.onClick(record) },
                actions = {
                    HSCellButton(
                        modifier = Modifier.testTag(TestTags.prepaidLinksAction(record.id)),
                        icon = painterResource(action.icon),
                        contentDescription = action.label,
                        iconTint = ComposeAppTheme.colors.white,
                        backgroundColor = ComposeAppTheme.colors.remus,
                        onClick = { action.onClick(record) },
                    )
                },
                content = { PrepaidLinkRow(record, background, onClick = { onOpen(record) }) },
            )
        }
    }
}

internal suspend fun setArchived(id: String, archived: Boolean) = withContext(Dispatchers.IO) {
    attempt { PrepaidLinkStore.instance.update(id) { it.copy(archived = archived) } }
}
