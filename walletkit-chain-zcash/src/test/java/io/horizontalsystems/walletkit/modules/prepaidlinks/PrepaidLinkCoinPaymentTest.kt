package io.horizontalsystems.walletkit.modules.prepaidlinks

import io.horizontalsystems.walletkit.modules.multiswap.history.SwapStatus
import org.junit.Assert.assertEquals
import org.junit.Test

class PrepaidLinkCoinPaymentTest {

    @Test
    fun noOrderLeavesTheStateAlone() {
        assertEquals(PrepaidLinkState.Created, stateFromOrders(PrepaidLinkState.Created, emptyList()))
        assertEquals(PrepaidLinkState.Paying, stateFromOrders(PrepaidLinkState.Paying, emptyList()))
    }

    @Test
    fun anyCompletedOrderFundsTheLink() {
        val statuses = listOf(SwapStatus.Refunded.name, SwapStatus.Completed.name)
        assertEquals(PrepaidLinkState.Funded, stateFromOrders(PrepaidLinkState.PaymentFailed, statuses))
    }

    @Test
    fun anOrderStillRunningKeepsItPaying() {
        val statuses = listOf(SwapStatus.Failed.name, "Depositing")
        assertEquals(PrepaidLinkState.Paying, stateFromOrders(PrepaidLinkState.Created, statuses))
    }

    @Test
    fun ordersThatAllEndedUnpaidFailIt() {
        val statuses = listOf(SwapStatus.Refunded.name, SwapStatus.Expired.name, SwapStatus.Failed.name)
        assertEquals(PrepaidLinkState.PaymentFailed, stateFromOrders(PrepaidLinkState.Paying, statuses))
    }

    @Test
    fun orderProgress_followsTheNewestRunningOrder() {
        val orders = listOf(
            OrderSnapshot(ADDRESS, SwapStatus.Depositing.name, 1_000L, 60L),
            OrderSnapshot(ADDRESS, SwapStatus.Swapping.name, 2_000L, 120L),
        )
        assertEquals(OrderProgress(SwapStatus.Swapping.name, 122_000L), orderProgress(orders, ADDRESS))
    }

    @Test
    fun orderProgress_ignoresEndedOrders() {
        val ended = listOf(SwapStatus.Completed, SwapStatus.Refunded, SwapStatus.Failed, SwapStatus.Expired)
            .mapIndexed { i, status -> OrderSnapshot(ADDRESS, status.name, 5_000L + i, 60L) }
        assertEquals(OrderProgress(null, null), orderProgress(ended, ADDRESS))
        val withRunning = ended + OrderSnapshot(ADDRESS, SwapStatus.Sending.name, 1_000L, null)
        assertEquals(OrderProgress(SwapStatus.Sending.name, null), orderProgress(withRunning, ADDRESS))
    }

    @Test
    fun orderProgress_addsTheQuotedSecondsToTheCommitTime() {
        val orders = listOf(OrderSnapshot(ADDRESS, SwapStatus.Depositing.name, 1_000_000L, 90L))
        assertEquals(1_090_000L, orderProgress(orders, ADDRESS).expectedAt)
    }

    @Test
    fun orderProgress_ignoresOrdersForOtherAddresses() {
        val orders = listOf(
            OrderSnapshot("u1other", SwapStatus.Swapping.name, 9_000L, 60L),
            OrderSnapshot(null, SwapStatus.Swapping.name, 9_000L, 60L),
        )
        assertEquals(OrderProgress(null, null), orderProgress(orders, ADDRESS))
    }

    private companion object {
        const val ADDRESS = "u1link"
    }
}
