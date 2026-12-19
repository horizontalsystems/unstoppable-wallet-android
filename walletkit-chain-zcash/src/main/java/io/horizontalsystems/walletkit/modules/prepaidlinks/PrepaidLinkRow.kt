package io.horizontalsystems.walletkit.modules.prepaidlinks

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.horizontalsystems.designkit.theme.ComposeAppTheme
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.uiv3.TestTags
import java.text.DateFormat
import java.util.Date

@Composable
internal fun PrepaidLinkRow(record: PrepaidLinkRecord, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(ComposeAppTheme.colors.tyler)
            .clickable(onClick = onClick)
            .testTag(TestTags.prepaidLinksItem(record.id))
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = PrepaidLinkAmounts.format(record.amount.toBigDecimal()),
                style = ComposeAppTheme.typography.body,
                color = ComposeAppTheme.colors.leah,
            )
            Text(
                text = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(record.createdAt)),
                style = ComposeAppTheme.typography.subhead,
                color = ComposeAppTheme.colors.grey,
            )
        }
        Text(
            text = stringResource(stateText(record.state)),
            style = ComposeAppTheme.typography.subhead,
            color = ComposeAppTheme.colors.grey,
        )
    }
}

private fun stateText(state: PrepaidLinkState): Int = when (state) {
    PrepaidLinkState.Sending -> R.string.PrepaidLinks_State_Sending
    PrepaidLinkState.Funded -> R.string.PrepaidLinks_State_Paid
    PrepaidLinkState.NotSent -> R.string.PrepaidLinks_State_NotSent
}
