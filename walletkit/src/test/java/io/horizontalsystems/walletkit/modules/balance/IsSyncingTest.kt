package io.horizontalsystems.walletkit.modules.balance

import io.horizontalsystems.walletkit.core.AdapterState
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// The loader turns for every stage of a sync, with or without a known progress
class IsSyncingTest {

    @Test
    fun syncingWithoutProgress() {
        assertTrue(isSyncing(AdapterState.Syncing()))
    }

    @Test
    fun syncingWithProgress() {
        assertTrue(isSyncing(AdapterState.Syncing(progress = 40)))
    }

    @Test
    fun downloading() {
        assertTrue(isSyncing(AdapterState.Downloading(progress = 5)))
    }

    @Test
    fun connecting() {
        assertTrue(isSyncing(AdapterState.Connecting))
    }

    @Test
    fun searchingTransactions() {
        assertTrue(isSyncing(AdapterState.SearchingTxs(count = 3)))
    }

    @Test
    fun synced() {
        assertFalse(isSyncing(AdapterState.Synced))
    }

    @Test
    fun notSynced() {
        assertFalse(isSyncing(AdapterState.NotSynced(Exception())))
    }

    @Test
    fun noState() {
        assertFalse(isSyncing(null))
    }
}
