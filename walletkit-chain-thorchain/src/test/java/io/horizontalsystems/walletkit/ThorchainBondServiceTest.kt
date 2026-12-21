package io.horizontalsystems.walletkit

import io.horizontalsystems.thorchainkit.models.NodeStatus
import io.horizontalsystems.walletkit.core.adapters.IThorchainBondAdapter
import io.horizontalsystems.walletkit.core.adapters.ThorchainBond
import io.horizontalsystems.walletkit.core.adapters.ThorchainNode
import io.horizontalsystems.walletkit.modules.thorchainbond.BondAction
import io.horizontalsystems.walletkit.modules.thorchainbond.BondError
import io.horizontalsystems.walletkit.modules.thorchainbond.ThorchainBondService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import io.horizontalsystems.walletkit.modules.thorchainbond.BondRefusedException
import org.junit.Test
import java.math.BigDecimal

class ThorchainBondServiceTest {

    private val nodeAddress = "thor1fj6zv7uvn0t898ch7sxlmjept7lfdnrer8rtpq"

    private class FakeAdapter(
        override var availableBalance: BigDecimal,
        var node: ThorchainNode?,
    ) : IThorchainBondAdapter {
        override val fee = BigDecimal("0.02")
        override var bonds: List<ThorchainBond> = emptyList()
        override val balanceUpdatedFlow = MutableSharedFlow<Unit>(replay = 1).apply { tryEmit(Unit) }
        override val transactionsUpdatedFlow = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
        var unsettled = false

        override fun hasUnsettledBond(nodeAddress: String): Boolean = unsettled

        val bonded = mutableListOf<BigDecimal>()
        val unbonded = mutableListOf<BigDecimal>()

        override suspend fun nodeInfo(nodeAddress: String): ThorchainNode? = node
        override suspend fun bond(nodeAddress: String, amount: BigDecimal): String {
            bonded += amount
            return "hash"
        }

        override suspend fun unbond(nodeAddress: String, amount: BigDecimal): String {
            unbonded += amount
            return "hash"
        }
    }

    private fun node(status: NodeStatus = NodeStatus.Standby, canBond: Boolean = true, bonded: String = "0") = ThorchainNode(
        address = nodeAddress,
        status = status,
        operatorFeePercent = BigDecimal("20"),
        canBond = canBond,
        bonded = BigDecimal(bonded),
        totalBond = BigDecimal("1000000"),
        pendingReward = BigDecimal.ZERO,
    )

    // runs [block] on a started service whose node has loaded
    private fun withService(
        adapter: FakeAdapter,
        action: BondAction,
        block: suspend (ThorchainBondService) -> Unit,
    ) = runBlocking {
        val scope = CoroutineScope(Dispatchers.Default + Job())
        try {
            val service = ThorchainBondService(adapter, action, nodeAddress, decimals = 8)
            service.start(scope)
            withTimeout(5_000) { service.stateFlow.first { !it.nodeLoading } }
            block(service)
        } finally {
            scope.cancel()
        }
    }

    // RUNE arriving while the form is open must lift the error without the amount being retyped
    @Test
    fun aBalanceChange_refreshesTheForm_withoutNewInput() {
        val adapter = FakeAdapter(availableBalance = BigDecimal("0.01"), node = node())

        withService(adapter, BondAction.Bond) { service ->
            service.setAmount(BigDecimal.ONE)
            val before = service.stateFlow.value
            assertEquals(BondError.InsufficientFee, before.error)
            assertFalse(before.canProceed)
            assertEquals(0, BigDecimal.ZERO.compareTo(before.availableBalance))

            adapter.availableBalance = BigDecimal("5")
            adapter.balanceUpdatedFlow.emit(Unit)

            val after = withTimeout(5_000) { service.stateFlow.first { it.canProceed } }
            assertNull(after.error)
            assertEquals(0, BigDecimal("4.98").compareTo(after.availableBalance))
            assertEquals(0, BigDecimal.ONE.compareTo(after.amount))
        }
    }

    // cut to fit, this would be an unbond of zero base units, which asks for the whole bond
    @Test
    fun anAmountBelowOneBaseUnit_cannotBeConfirmed() {
        val adapter = FakeAdapter(availableBalance = BigDecimal("5"), node = node(bonded = "3"))

        withService(adapter, BondAction.Unbond) { service ->
            service.setAmount(BigDecimal("0.000000001"))

            val state = service.stateFlow.value
            assertEquals(BondError.TooPrecise, state.error)
            assertFalse(state.canProceed)
        }
    }

    @Test
    fun unbondingTheWholeBond_asksForEverything_andLessAsksForThatAmount() {
        val adapter = FakeAdapter(availableBalance = BigDecimal("5"), node = node(bonded = "3"))

        withService(adapter, BondAction.Unbond) { service ->
            service.setAmount(BigDecimal("3"))
            assertTrue(service.stateFlow.value.canProceed)
            service.send()

            service.setAmount(BigDecimal("1.5"))
            service.send()
        }

        // zero is THORChain's "all": rewards added since the amount was read come back too
        assertEquals(0, BigDecimal.ZERO.compareTo(adapter.unbonded[0]))
        assertEquals(0, BigDecimal("1.5").compareTo(adapter.unbonded[1]))
    }

    @Test
    fun aBondIsRefused_beforeItIsPaidFor() {
        fun error(node: ThorchainNode?, action: BondAction, amount: String = "1"): BondError? {
            var result: BondError? = null
            withService(FakeAdapter(BigDecimal("5"), node), action) { service ->
                service.setAmount(BigDecimal(amount))
                result = service.stateFlow.value.error
            }
            return result
        }

        assertEquals(BondError.NotANode, error(null, BondAction.Bond))
        assertEquals(BondError.NotWhitelisted, error(node(canBond = false), BondAction.Bond))
        assertEquals(BondError.NodeReady, error(node(status = NodeStatus.Ready), BondAction.Bond))
        assertEquals(BondError.NodeActive, error(node(status = NodeStatus.Active, bonded = "3"), BondAction.Unbond))
        assertEquals(BondError.InsufficientBalance, error(node(), BondAction.Bond, amount = "4.99"))
        assertNull(error(node(), BondAction.Bond, amount = "4.98"))
        // bonding more to an active node is allowed
        assertNull(error(node(status = NodeStatus.Active), BondAction.Bond))
    }

    // The form was checked while the node was on standby. A churn made it active before the
    // user confirmed: THORNode would refuse the unbond and keep the fee, so it is not signed.
    @Test
    fun aNodeThatTurnedActiveSinceTheFormOpened_isNotUnbondedFrom() {
        val adapter = FakeAdapter(availableBalance = BigDecimal("5"), node = node(bonded = "3"))

        withService(adapter, BondAction.Unbond) { service ->
            service.setAmount(BigDecimal.ONE)
            assertTrue(service.stateFlow.value.canProceed)

            adapter.node = node(status = NodeStatus.Active, bonded = "3")
            try {
                service.send()
                fail("expected the unbond to be refused")
            } catch (expected: BondRefusedException) {
                assertEquals(BondError.NodeActive, expected.error)
            }

            assertTrue(adapter.unbonded.isEmpty())
            // the form the user returns to says why
            assertEquals(BondError.NodeActive, service.stateFlow.value.error)
        }
    }

    // the operator took the address off the node's list after the form opened
    @Test
    fun aNodeThatNoLongerListsTheWallet_isNotBondedTo() {
        val adapter = FakeAdapter(availableBalance = BigDecimal("5"), node = node())

        withService(adapter, BondAction.Bond) { service ->
            service.setAmount(BigDecimal.ONE)

            adapter.node = node(canBond = false)
            try {
                service.send()
                fail("expected the bond to be refused")
            } catch (expected: BondRefusedException) {
                assertEquals(BondError.NotWhitelisted, expected.error)
            }

            assertTrue(adapter.bonded.isEmpty())
        }
    }

    // The first bond's answer was lost and the form that said so is closed. Opened again, the
    // form must not let a second bond through while the first has no outcome.
    @Test
    fun anEarlierBondWithoutAnOutcome_holdsTheForm_untilItSettles() {
        val adapter = FakeAdapter(availableBalance = BigDecimal("5"), node = node()).apply { unsettled = true }

        withService(adapter, BondAction.Bond) { service ->
            service.setAmount(BigDecimal.ONE)
            val held = service.stateFlow.value
            assertEquals(BondError.Unsettled, held.error)
            assertFalse(held.canProceed)

            adapter.unsettled = false
            // the flow replays nothing: wait for the service to be listening
            withTimeout(5_000) { adapter.transactionsUpdatedFlow.subscriptionCount.first { it > 0 } }
            adapter.transactionsUpdatedFlow.emit(Unit)

            val free = withTimeout(5_000) { service.stateFlow.first { it.canProceed } }
            assertNull(free.error)
        }
    }

    // sent from elsewhere after this form was checked: looked at again at the moment of sending
    @Test
    fun aBondThatBecameUnsettledSinceTheFormOpened_stopsTheSend() {
        val adapter = FakeAdapter(availableBalance = BigDecimal("5"), node = node())

        withService(adapter, BondAction.Bond) { service ->
            service.setAmount(BigDecimal.ONE)

            adapter.unsettled = true
            try {
                service.send()
                fail("expected the bond to be held back")
            } catch (expected: BondRefusedException) {
                assertEquals(BondError.Unsettled, expected.error)
            }

            assertTrue(adapter.bonded.isEmpty())
        }
    }

    // A churn added a reward between the form and the confirmation. The user asked for all
    // of the 3 RUNE the form showed: everything is asked for, not 3 of the 3.1 now there.
    @Test
    fun theWholeBondTheFormShowed_isStillEverything_whenTheBondHasGrown() {
        val adapter = FakeAdapter(availableBalance = BigDecimal("5"), node = node(bonded = "3"))

        withService(adapter, BondAction.Unbond) { service ->
            service.setAmount(BigDecimal("3"))

            adapter.node = node(bonded = "3.1")
            service.send()

            assertEquals(1, adapter.unbonded.size)
            assertEquals(0, BigDecimal.ZERO.compareTo(adapter.unbonded.single()))
        }
    }

    // a part of the bond stays that exact part, whatever the bond has grown to
    @Test
    fun aPartOfTheBond_isSentAsTyped_whenTheBondHasGrown() {
        val adapter = FakeAdapter(availableBalance = BigDecimal("5"), node = node(bonded = "3"))

        withService(adapter, BondAction.Unbond) { service ->
            service.setAmount(BigDecimal("1.5"))

            adapter.node = node(bonded = "3.1")
            service.send()

            assertEquals(0, BigDecimal("1.5").compareTo(adapter.unbonded.single()))
        }
    }
}
