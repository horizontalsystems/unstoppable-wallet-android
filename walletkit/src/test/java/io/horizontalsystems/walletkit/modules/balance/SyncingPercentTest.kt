package io.horizontalsystems.walletkit.modules.balance

import io.horizontalsystems.marketkit.models.BlockchainType
import io.horizontalsystems.walletkit.core.AdapterState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

// A percentage is shown only where the chain reports a figure the user can follow
class SyncingPercentTest {

    @Test
    fun blockScanningChainWithProgress() {
        assertEquals(40, syncingPercent(AdapterState.Syncing(progress = 40), BlockchainType.Bitcoin))
        assertEquals(7, syncingPercent(AdapterState.Syncing(progress = 7), BlockchainType.Monero))
    }

    @Test
    fun blockScanningChainWithoutProgress() {
        assertNull(syncingPercent(AdapterState.Syncing(), BlockchainType.Zcash))
    }

    @Test
    fun otherChainWithProgress() {
        assertNull(syncingPercent(AdapterState.Syncing(progress = 40), BlockchainType.Ethereum))
    }

    @Test
    fun downloadingWithProgress() {
        assertEquals(5, syncingPercent(AdapterState.Downloading(progress = 5), BlockchainType.Ethereum))
    }

    @Test
    fun downloadingWithoutProgress() {
        assertNull(syncingPercent(AdapterState.Downloading(), BlockchainType.Bitcoin))
    }

    @Test
    fun stagesWithoutAFigure() {
        assertNull(syncingPercent(AdapterState.Connecting, BlockchainType.Monero))
        assertNull(syncingPercent(AdapterState.SearchingTxs(count = 3), BlockchainType.Bitcoin))
    }

    @Test
    fun notSyncing() {
        assertNull(syncingPercent(AdapterState.Synced, BlockchainType.Bitcoin))
        assertNull(syncingPercent(AdapterState.NotSynced(Exception()), BlockchainType.Bitcoin))
        assertNull(syncingPercent(null, BlockchainType.Bitcoin))
    }
}
