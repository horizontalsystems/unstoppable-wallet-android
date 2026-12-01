package io.horizontalsystems.walletkit.uiv3.components

import androidx.compose.foundation.layout.size
import androidx.compose.material.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.horizontalsystems.designkit.theme.ComposeAppTheme
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.ui.compose.components.caption_grey
import io.horizontalsystems.walletkit.ui.compose.components.caption_jacob
import io.horizontalsystems.walletkit.ui.compose.components.caption_lucian
import io.horizontalsystems.walletkit.ui.compose.components.caption_remus

/**
 * Reachability of a single node/server, as measured by a chain's node ping.
 *
 * Latency thresholds are chain-specific — a gRPC-over-TLS round trip is not comparable to an HTTP
 * JSON-RPC one — so each chain's view model classifies its own [Level] before reaching the badge.
 */
sealed interface PingState {
    object Loading : PingState
    object Unreachable : PingState

    /** The ping could not be made, so nothing is known about the node. Not the node's failure. */
    object NotChecked : PingState

    /** The node answers but has not caught up with the chain. */
    object NotSynced : PingState
    data class Reachable(val responseTimeMs: Int, val level: Level) : PingState

    enum class Level { Good, Medium, Slow }
}

@Composable
fun PingBadge(ping: PingState) {
    when (ping) {
        PingState.Loading -> {
            CircularProgressIndicator(
                modifier = Modifier.size(16.dp),
                color = ComposeAppTheme.colors.grey,
                strokeWidth = 2.dp
            )
        }

        PingState.Unreachable -> {
            caption_lucian(text = stringResource(R.string.NetworkSettings_Unreachable))
        }

        PingState.NotChecked -> {
            caption_grey(text = "—")
        }

        PingState.NotSynced -> {
            caption_jacob(text = stringResource(R.string.NetworkSettings_NotSynced))
        }

        is PingState.Reachable -> {
            val text = stringResource(R.string.NetworkSettings_Latency, ping.responseTimeMs)
            when (ping.level) {
                PingState.Level.Good -> caption_remus(text = text)
                PingState.Level.Medium -> caption_jacob(text = text)
                PingState.Level.Slow -> caption_grey(text = text)
            }
        }
    }
}

object PingStates {
    /**
     * The state of every node after a ping. [results] is null when the ping itself could not
     * be made: then nothing is known about any node, and none is shown as unreachable. A node
     * the ping gave no result for did not answer it.
     */
    fun of(nodes: List<String>, results: Map<String, PingState>?): Map<String, PingState> =
        nodes.associateWith { node ->
            if (results == null) PingState.NotChecked else results[node] ?: PingState.Unreachable
        }
}
