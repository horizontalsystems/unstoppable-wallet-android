package io.horizontalsystems.walletkit.modules.thorchainbond

import androidx.annotation.StringRes
import io.horizontalsystems.thorchainkit.models.NodeStatus
import io.horizontalsystems.walletkit.R

/**
 * A node's status in the words shown to a bond provider.
 *
 * THORChain's own names are not shown. One of them is "Whitelisted", which next to a node the
 * operator has just whitelisted the wallet on reads as the wallet's standing, not the node's. What
 * a provider needs is whether the node is earning: a registered node and one on standby are the
 * same to them, so they share a label. The labels are kept to a word or two because they share
 * their line with other text and are translated.
 */
@get:StringRes
val NodeStatus.title: Int
    get() = when (this) {
        NodeStatus.Active -> R.string.Thorchain_Bond_Status_Active
        NodeStatus.Whitelisted,
        NodeStatus.Standby -> R.string.Thorchain_Bond_Status_NotActive
        NodeStatus.Ready -> R.string.Thorchain_Bond_Status_Activating
        NodeStatus.Disabled -> R.string.Thorchain_Bond_Status_Disabled
        NodeStatus.Unknown -> R.string.Thorchain_Bond_Status_Unknown
    }
