package io.horizontalsystems.walletkit.modules.send

import io.horizontalsystems.marketkit.models.Blockchain
import io.horizontalsystems.marketkit.models.BlockchainType
import io.horizontalsystems.marketkit.models.Coin
import io.horizontalsystems.marketkit.models.Token
import io.horizontalsystems.marketkit.models.TokenType
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.core.chain.NodeError
import io.horizontalsystems.walletkit.core.ethereum.CautionViewItem
import io.horizontalsystems.walletkit.modules.multiswap.DepositMaybeSentException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException

class SendDeliveryGuardTest {

    private val zcash = Token(Coin("zcash", "Zcash", "ZEC"), Blockchain(BlockchainType.Zcash, "Zcash", null), TokenType.Native, 8)

    private class BeforeBroadcast : Exception("node is unreachable")
    private class MaybeBroadcast : Exception("no answer to the broadcast")
    private class MaybeBroadcastOf(val hash: String) : Exception("no answer to the broadcast of $hash")
    private class PartlyBroadcast : Exception("the second transaction was refused")

    private var switches = 0
    private var onSwitch: () -> Unit = {}

    // The ids of the transfers the wallet lists as sent once the chain runs on the other node
    private var sentAfter: List<String> = listOf("earlier")
    private var nodesHaveIt = false
    private var time = 1_000_000_000L

    // Every caution the screen was given, in order; null is the caution taken away
    private val shown = mutableListOf<CautionViewItem?>()

    private fun failover(switchesNode: Boolean = true) = SendNodeFailover(
        token = zcash,
        classify = {
            when (it) {
                is BeforeBroadcast -> NodeError(preBroadcast = true)
                is MaybeBroadcast -> NodeError(preBroadcast = false)
                is MaybeBroadcastOf -> NodeError(preBroadcast = false, transactionHash = it.hash)
                is PartlyBroadcast -> NodeError(preBroadcast = false, partlySent = true)
                else -> null
            }
        },
        switchNode = {
            switches++
            onSwitch()
            "node-b".takeIf { switchesNode }
        },
        backgroundScope = CoroutineScope(Dispatchers.Unconfined),
        sentTransferIds = { if (switches == 0) listOf("earlier") else sentAfter },
        lookupTimeMs = 3_000,
        lookupIntervalMs = 1_000,
        now = { time },
        wait = { time += it },
        switchesNode = switchesNode,
        sentOnChain = { nodesHaveIt },
    )

    private fun guard(failover: SendNodeFailover = failover()): SendDeliveryGuard {
        lateinit var guard: SendDeliveryGuard
        guard = SendDeliveryGuard(
            failover = failover,
            string = { id, args -> text(id, *args) },
            onChange = { shown.add(guard.caution) },
        )
        return guard
    }

    private fun text(id: Int, vararg args: Any) = (listOf(id) + args).joinToString(":")

    private fun maybeSent(text: String) =
        CautionViewItem(text(R.string.Send_MaybeSent_Title), text, CautionViewItem.Type.Error)

    private suspend fun failureOf(guard: SendDeliveryGuard, error: Throwable): Throwable {
        val hash = try {
            guard.deliveredHash(error)
        } catch (e: CancellationException) {
            throw e
        } catch (expected: Throwable) {
            return expected
        }
        throw AssertionError("The deposit was reported as delivered: $hash")
    }

    // The send itself, with the guard around it

    @Test
    fun sendThatSucceedsGivesItsHashAndShowsNothing() = runBlocking {
        assertEquals("the-deposit", guard().hashOfPayment { "the-deposit" })
        // A chain that names no hash, such as TON
        assertNull(guard().hashOfPayment { null })

        assertEquals(emptyList<CautionViewItem>(), shown.filterNotNull())
        assertEquals(0, switches)
    }

    @Test
    fun sendThatSucceedsClosesTheSend() = runBlocking {
        val guard = guard()
        assertTrue(guard.sendAllowed)

        guard.hashOfPayment { "the-deposit" }

        assertFalse(guard.sendAllowed)
        try {
            guard.requireNothingMaybeSent()
            fail("A second send was let through")
        } catch (expected: DepositMaybeSentException) {
            assertEquals(text(R.string.Send_MaybeSent_Description), expected.message)
        }
    }

    // The first send goes on after its screen was left, and the new screen offers Send
    @Test
    fun secondSendIsRefusedWhileTheFirstIsRunning() = runBlocking {
        val guard = guard()
        val answer = CompletableDeferred<Unit>()
        val refusal = IOException("refused")
        var failure: Throwable? = null
        val first = launch(start = CoroutineStart.UNDISPATCHED) {
            failure = runCatching { guard.hashOfPayment { answer.await(); throw refusal } }.exceptionOrNull()
        }
        assertFalse(guard.sendAllowed)
        // The screen has been told to close Send
        assertEquals(1, shown.size)

        var secondRan = false
        try {
            guard.hashOfPayment { secondRan = true; null }
            fail("A second send was let through")
        } catch (expected: DepositMaybeSentException) {
            assertEquals(text(R.string.Send_MaybeSent_Description), expected.message)
        }
        assertFalse(secondRan)
        assertFalse(guard.sendAllowed)

        answer.complete(Unit)
        first.join()
        assertSame(refusal, failure)
        assertTrue(guard.sendAllowed)
        assertEquals("the-deposit", guard.hashOfPayment { "the-deposit" })
    }

    // A broadcast that cannot be cut short returns its hash although the screen was left
    @Test
    fun sendThatSucceedsAfterTheScreenWasLeftGivesItsHashAndTheCaution() = runBlocking {
        val guard = guard()
        var hash: String? = null

        val screen = launch {
            hash = guard.hashOfPayment {
                currentCoroutineContext().cancel()
                "the-deposit"
            }
        }
        screen.join()

        assertEquals("the-deposit", hash)
        assertFalse(guard.sendAllowed)
        assertEquals(maybeSent(text(R.string.Send_MaybeSent_Description)), guard.caution)
    }

    @Test
    fun sendThatFailsAfterTheBroadcastGivesTheHashTheDepositIsFoundBy() = runBlocking {
        val guard = guard()
        sentAfter = listOf("the-deposit", "earlier")

        assertEquals("the-deposit", guard.hashOfPayment { throw MaybeBroadcastOf("the-deposit") })
        assertNull(guard.caution)
    }

    @Test
    fun sendThatFailsAndIsNotFoundClosesTheSend() = runBlocking {
        val guard = guard()

        try {
            guard.hashOfPayment { throw MaybeBroadcastOf("the-deposit") }
            fail("The deposit was reported as delivered")
        } catch (expected: DepositMaybeSentException) {
            assertEquals(maybeSent(expected.message!!), guard.caution)
        }
    }

    @Test
    fun sendThatFailsBeforeTheBroadcastFailsAsItDid() = runBlocking {
        val guard = guard()
        val error = BeforeBroadcast()

        try {
            guard.hashOfPayment { throw error }
            fail("The failure was swallowed")
        } catch (expected: BeforeBroadcast) {
            assertSame(error, expected)
        }
        assertNull(guard.caution)
        assertTrue(guard.sendAllowed)
        assertEquals(0, switches)
    }

    // The screen was left during the send itself, and its view model can outlive that. The
    // deposit may be out or not, and no transaction is named to look for: the chain is not
    // moved, and Send must not open again
    @Test
    fun sendThatIsCancelledLeavesTheSendClosed() = runBlocking {
        val guard = guard()

        try {
            guard.hashOfPayment { throw CancellationException("the screen was left") }
            fail("The cancellation was swallowed")
        } catch (expected: CancellationException) {
            assertEquals("the screen was left", expected.message)
        }

        assertEquals(maybeSent(text(R.string.Send_MaybeSent_Description)), guard.caution)
        assertEquals(0, switches)
        try {
            guard.requireNothingMaybeSent()
            fail("A second send was let through")
        } catch (expected: DepositMaybeSentException) {
            assertEquals(guard.caution?.text, expected.message)
        }
    }

    // A failure that sent nothing is the caller's as it is: the screen shows what it showed
    // before, and Send stays open for another press

    @Test
    fun failureThatIsNotTheNodesIsThrownAgainAsItIs() = runBlocking {
        val guard = guard()
        val error = IOException("not enough money")

        assertSame(error, failureOf(guard, error))
        assertNull(guard.caution)
        assertEquals(emptyList<CautionViewItem?>(), shown)
        guard.requireNothingMaybeSent()
    }

    // This screen keeps its send service, so the chain is not moved under it
    @Test
    fun nodeFailingBeforeTheBroadcastIsThrownAgainAndMovesNothing() = runBlocking {
        val guard = guard()
        val error = BeforeBroadcast()

        assertSame(error, failureOf(guard, error))
        assertEquals(0, switches)
        assertNull(guard.caution)
        guard.requireNothingMaybeSent()
    }

    // The deposit may be out and is not found: the caution stays and nothing is sent again

    @Test
    fun depositThatIsNotFoundLeavesTheCautionThatNamesTheNodeMovedTo() = runBlocking {
        val guard = guard()
        val notFound = text(R.string.Send_MaybeSent_NotFound, "node-b")

        val failure = failureOf(guard, MaybeBroadcastOf("the-deposit"))

        assertEquals(notFound, (failure as DepositMaybeSentException).message)
        assertEquals(maybeSent(notFound), guard.caution)
        assertEquals(1, switches)
    }

    @Test
    fun sendIsRefusedWhileTheCautionIsSet() = runBlocking {
        val guard = guard()
        failureOf(guard, MaybeBroadcastOf("the-deposit"))

        try {
            guard.requireNothingMaybeSent()
            fail("A second send was let through")
        } catch (expected: DepositMaybeSentException) {
            assertEquals(guard.caution?.text, expected.message)
        }
    }

    // While the chain is moved and the wallet syncs there, the screen says what is being done
    @Test
    fun screenSaysThatItIsCheckingWhileTheChainIsMoved() = runBlocking {
        val guard = guard()
        var duringTheMove: CautionViewItem? = null
        onSwitch = { duringTheMove = guard.caution }

        failureOf(guard, MaybeBroadcastOf("the-deposit"))

        assertEquals(maybeSent(text(R.string.Send_MaybeSent_Checking)), duringTheMove)
    }

    // The chain did not name the transaction, so nothing can be looked for
    @Test
    fun depositTheChainDidNotNameLeavesTheGeneralCaution() = runBlocking {
        val guard = guard()
        sentAfter = listOf("another-payment", "earlier")

        val failure = failureOf(guard, MaybeBroadcast())

        assertEquals(text(R.string.Send_MaybeSent_Description), (failure as DepositMaybeSentException).message)
        assertEquals(maybeSent(text(R.string.Send_MaybeSent_Description)), guard.caution)
    }

    // A part of the deposit is out. The part the wallet lists is not the deposit
    @Test
    fun partlySentDepositIsNeverReportedAsDelivered() = runBlocking {
        val guard = guard()
        sentAfter = listOf("the-first-part", "earlier")

        val failure = failureOf(guard, PartlyBroadcast())

        assertEquals(text(R.string.Send_MaybeSent_Description), (failure as DepositMaybeSentException).message)
        assertEquals(maybeSent(text(R.string.Send_MaybeSent_Description)), guard.caution)
    }

    // The deposit is out after all: the payment is recorded as sent, with the deposit's hash

    @Test
    fun depositTheWalletListsIsDeliveredAndTheCautionIsTakenAway() = runBlocking {
        val guard = guard()
        sentAfter = listOf("the-deposit", "earlier")

        assertEquals("the-deposit", guard.deliveredHash(MaybeBroadcastOf("THE-DEPOSIT")))

        assertNull(guard.caution)
        assertEquals(listOf(maybeSent(text(R.string.Send_MaybeSent_Checking)), null), shown)
        guard.requireNothingMaybeSent()
    }

    // A chain whose kit goes through its nodes by itself, such as Tron: its nodes are asked
    // directly, which takes seconds, so the screen shows no warning in between

    @Test
    fun depositANodeHasIsDeliveredWithoutAWarningOnAChainThatIsNotMoved() = runBlocking {
        val guard = guard(failover(switchesNode = false))
        nodesHaveIt = true

        assertEquals("the-deposit", guard.deliveredHash(MaybeBroadcastOf("the-deposit")))

        assertNull(guard.caution)
        assertEquals(listOf<CautionViewItem?>(null), shown)
    }

    @Test
    fun depositNoNodeHasLeavesTheGeneralCautionOnAChainThatIsNotMoved() = runBlocking {
        val guard = guard(failover(switchesNode = false))

        val failure = failureOf(guard, MaybeBroadcastOf("the-deposit"))

        assertEquals(text(R.string.Send_MaybeSent_Description), (failure as DepositMaybeSentException).message)
        assertEquals(listOf<CautionViewItem?>(maybeSent(text(R.string.Send_MaybeSent_Description))), shown)
    }

    // The screen is left while the deposit is looked for, and its view model can outlive that:
    // the answer never came, so Send must not open again

    @Test
    fun checkThatIsCutShortLeavesTheSendClosed() = runBlocking {
        val guard = guard(failover(switchesNode = false))
        onSwitch = { throw CancellationException("the screen was left") }

        try {
            guard.deliveredHash(MaybeBroadcastOf("the-deposit"))
            fail("The check was not cut short")
        } catch (expected: CancellationException) {
            assertEquals(maybeSent(text(R.string.Send_MaybeSent_Description)), guard.caution)
        }
    }

    @Test
    fun checkThatIsCutShortReplacesTheCheckingText() = runBlocking {
        val guard = guard()
        onSwitch = { throw CancellationException("the screen was left") }

        try {
            guard.deliveredHash(MaybeBroadcastOf("the-deposit"))
            fail("The check was not cut short")
        } catch (expected: CancellationException) {
            assertEquals(maybeSent(text(R.string.Send_MaybeSent_Description)), guard.caution)
        }
    }
}
