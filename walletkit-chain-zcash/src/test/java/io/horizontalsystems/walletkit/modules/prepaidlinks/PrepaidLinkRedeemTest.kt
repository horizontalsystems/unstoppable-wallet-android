package io.horizontalsystems.walletkit.modules.prepaidlinks

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

class PrepaidLinkRedeemTest {

    private val ready = RedeemStep.Ready(BigDecimal("0.001"), BigDecimal("0.0001"))

    @Test
    fun unifiedAndSaplingAddresses_areShielded() {
        assertTrue(isShielded("u1abc"))
        assertTrue(isShielded("zs1abc"))
    }

    @Test
    fun transparentAddresses_areNotShielded() {
        assertFalse(isShielded("t1abc"))
        assertFalse(isShielded("t3abc"))
        assertFalse(isShielded("tex1abc"))
    }

    @Test
    fun unregisteredName_staysOnEntryWithNotFound() {
        assertEquals(RedeemStep.ForwardEntry(ready, ForwardError.NotFound), forwardStepOf(ready, "alice.zec", null))
    }

    @Test
    fun nameWithPublicAddress_staysOnEntryWithNotShielded() {
        assertEquals(
            RedeemStep.ForwardEntry(ready, ForwardError.NotShielded),
            forwardStepOf(ready, "alice.zec", "t1abc"),
        )
    }

    @Test
    fun nameWithShieldedAddress_goesToConfirmWithThatAddress() {
        assertEquals(
            RedeemStep.ForwardConfirm(ready, ForwardTarget("alice.zec", "u1abc")),
            forwardStepOf(ready, "alice.zec", "u1abc"),
        )
    }

    @Test
    fun outcomesACheckCannotChange_areFinal() {
        assertTrue(isFinal(RedeemStep.Redeemed(null, null)))
        assertTrue(isFinal(RedeemStep.Empty))
        listOf(
            RedeemError.InvalidLink,
            RedeemError.Expired,
            RedeemError.WrongNetwork,
            RedeemError.NoZcashWallet,
            RedeemError.NothingToRedeem,
        ).forEach { assertTrue(it.name, isFinal(RedeemStep.Failed(it))) }
    }

    @Test
    fun retryableErrorsAndOpenSteps_areNotFinal() {
        listOf(RedeemError.InUse, RedeemError.SyncFailed, RedeemError.NotSubmitted, RedeemError.Unknown)
            .forEach { assertFalse(it.name, isFinal(RedeemStep.Failed(it))) }
        assertFalse(isFinal(ready))
        assertFalse(isFinal(RedeemStep.Pending(BigDecimal.ONE, 3)))
        assertFalse(isFinal(RedeemStep.Checking))
    }
}
