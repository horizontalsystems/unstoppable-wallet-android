package io.horizontalsystems.walletkit.modules.moneronetwork

import androidx.lifecycle.viewModelScope
import io.horizontalsystems.walletkit.core.ViewModelUiState
import io.horizontalsystems.walletkit.core.managers.MoneroNodeManager
import io.horizontalsystems.walletkit.core.managers.MoneroNodeManager.MoneroNode
import io.horizontalsystems.walletkit.core.managers.MoneroNodeManager.NodePingResult
import io.horizontalsystems.walletkit.uiv3.components.PingState
import io.horizontalsystems.walletkit.uiv3.components.PingStates
import io.horizontalsystems.monerokit.NodePingResult as KitNodePingResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

class MoneroNetworkViewModel(
    private val moneroNodeManager: MoneroNodeManager
) : ViewModelUiState<MoneroNetworkViewModel.ViewState>() {

    val title = "Monero"

    private var pingStates: Map<String, PingState> = emptyMap()
    private var pingJob: Job? = null

    override fun createState(): ViewState {
        val selectedNode = moneroNodeManager.currentNode
        return ViewState(
            autoSelectEnabled = moneroNodeManager.autoSelectEnabled,
            defaultItems = viewItems(moneroNodeManager.defaultNodes, selectedNode),
            customItems = viewItems(moneroNodeManager.customNodes, selectedNode)
        )
    }

    init {
        viewModelScope.launch {
            try {
                moneroNodeManager.nodesUpdatedFlow.collect {
                    pingNodes()
                }
            } catch (e: Exception) {
                // nodesUpdatedFlow is a MutableSharedFlow and does not throw in normal operation
            }
        }
        pingNodes()
    }

    private fun viewItems(nodes: List<MoneroNode>, selectedNode: MoneroNode): List<ViewItem> =
        nodes.map { node ->
            ViewItem(
                node = node,
                id = node.host,
                name = node.name,
                url = node.host,
                selected = node == selectedNode,
                ping = pingStates[node.serialized] ?: PingState.Loading
            )
        }

    fun onSelectNode(node: MoneroNode) {
        if (moneroNodeManager.currentNode == node) return
        moneroNodeManager.save(node)
        emitState()
    }

    fun onToggleAutoSelect(enabled: Boolean) {
        moneroNodeManager.autoSelectEnabled = enabled
        // re-ping; when enabled the node is left once results arrive if it turns out to be bad
        pingNodes()
    }

    fun onRemoveCustomNode(node: MoneroNode) {
        moneroNodeManager.delete(node)
    }

    fun refresh() {
        pingNodes()
    }

    private fun pingNodes() {
        val nodes = moneroNodeManager.allNodes

        pingStates = nodes.associate { it.serialized to PingState.Loading }
        emitState()

        pingJob?.cancel()
        pingJob = viewModelScope.launch {
            var failure: Exception? = null
            val results = try {
                moneroNodeManager.pingNodes(nodes.map { it.serialized })
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // The ping itself failed: that says nothing about any node
                failure = e
                null
            }
            pingStates = PingStates.of(
                nodes.map { it.serialized }, results?.associate { it.serialized to pingState(it) }, failure
            )
            if (results != null && moneroNodeManager.autoSelectEnabled) {
                leaveABadNode(nodes, results)
            }
            emitState()
        }
    }

    // The same rule Auto-Select applies at startup: the node is kept unless it did not answer,
    // is behind the others or is clearly slower than the fastest one
    private fun leaveABadNode(nodes: List<MoneroNode>, results: List<NodePingResult>) {
        val better = MoneroNodeManager.nodeToMoveTo(moneroNodeManager.currentNode, nodes, results) ?: return

        moneroNodeManager.save(better)
    }

    private fun pingState(result: NodePingResult): PingState {
        if (!result.isValid || result.responseTime >= Double.MAX_VALUE) {
            return PingState.Unreachable
        }
        val level = when {
            result.responseTime <= KitNodePingResult.PING_GOOD -> PingState.Level.Good
            result.responseTime <= KitNodePingResult.PING_MEDIUM -> PingState.Level.Medium
            else -> PingState.Level.Slow
        }
        return PingState.Reachable(result.responseTime.toInt(), level)
    }

    data class ViewItem(
        val node: MoneroNode,
        val id: String,
        val name: String,
        val url: String,
        val selected: Boolean,
        val ping: PingState,
    )

    data class ViewState(
        val autoSelectEnabled: Boolean,
        val defaultItems: List<ViewItem>,
        val customItems: List<ViewItem>,
    )
}
