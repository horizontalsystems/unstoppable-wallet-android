package io.horizontalsystems.walletkit.modules.prepaidlinks

import org.junit.Assert.assertEquals
import org.junit.Test

class PrepaidLinkGroupTest {

    private fun record(state: PrepaidLinkState, chain: PrepaidLinkChainStatus? = null) = PrepaidLinkRecord(
        id = "id",
        link = "link",
        address = "u1link",
        amount = "0.001",
        description = null,
        createdAt = System.currentTimeMillis(),
        state = state,
        chainStatus = chain,
        fundsSeen = chain != null && chain != PrepaidLinkChainStatus.NoFunds,
    )

    @Test
    fun readyLink_isInReady() =
        assertEquals(PrepaidLinkGroup.Ready, groupOf(record(PrepaidLinkState.Funded, PrepaidLinkChainStatus.Ready)))

    @Test
    fun redeemedLink_isInRedeemed() =
        assertEquals(PrepaidLinkGroup.Redeemed, groupOf(record(PrepaidLinkState.Funded, PrepaidLinkChainStatus.Redeemed)))

    @Test
    fun confirmingOrSendingLink_isInProgress() {
        assertEquals(PrepaidLinkGroup.InProgress, groupOf(record(PrepaidLinkState.Funded, PrepaidLinkChainStatus.Confirming)))
        assertEquals(PrepaidLinkGroup.InProgress, groupOf(record(PrepaidLinkState.Sending)))
        assertEquals(PrepaidLinkGroup.InProgress, groupOf(record(PrepaidLinkState.Paying)))
    }

    @Test
    fun unpaidOrFailedLink_isInNotPaid() {
        assertEquals(PrepaidLinkGroup.NotPaid, groupOf(record(PrepaidLinkState.Created)))
        assertEquals(PrepaidLinkGroup.NotPaid, groupOf(record(PrepaidLinkState.NotSent)))
        assertEquals(PrepaidLinkGroup.NotPaid, groupOf(record(PrepaidLinkState.PaymentFailed)))
    }
}
