package io.horizontalsystems.walletkit.modules.send

import io.horizontalsystems.marketkit.models.Blockchain
import io.horizontalsystems.marketkit.models.BlockchainType
import io.horizontalsystems.marketkit.models.Coin
import io.horizontalsystems.marketkit.models.Token
import io.horizontalsystems.marketkit.models.TokenType
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.core.chain.NodeError
import io.horizontalsystems.walletkit.core.chain.NodeSwitchUnfinishedException
import io.horizontalsystems.walletkit.entities.transactionrecords.TransactionRecord
import io.horizontalsystems.walletkit.modules.send.SendNodeFailover.Adoption
import io.horizontalsystems.walletkit.modules.send.SendNodeFailover.Delivery
import io.horizontalsystems.walletkit.modules.send.SendNodeFailover.Outcome
import io.horizontalsystems.walletkit.testutil.FakeTransactionRecord
import io.horizontalsystems.walletkit.testutil.fakeTransactionSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException
import java.util.Collections
import java.util.concurrent.CountDownLatch
import kotlin.concurrent.thread

class SendNodeFailoverTest {

    private val monero = Token(Coin("monero", "Monero", "XMR"), Blockchain(BlockchainType.Monero, "Monero", null), TokenType.Native, 12)

    private class BeforeBroadcast : Exception("node is unreachable")
    private class MaybeBroadcast : Exception("no answer to the broadcast")
    private class MaybeBroadcastOf(val hash: String) : Exception("no answer to the broadcast of $hash")
    private class PartlyBroadcast : Exception("the second transaction was refused")

    private var otherNode: String? = "node-b"
    private var switches = 0
    private var onSwitch: () -> Unit = {}

    // The ids of the transfers the wallet lists as sent: before the node is changed, and after
    private var sentBefore: List<String> = listOf("earlier")
    private var sentAfter: List<String> = listOf("earlier")
    private var listFails = false
    private val sendStartedAt = 1_000_000_000L
    private var time = sendStartedAt

    // The adapter the chain runs on; a node change replaces it
    private var adapter: Any? = "adapter on node-a"

    // What the chain's nodes say when asked for a transaction directly
    private var nodesHaveIt: () -> Boolean = { false }
    private val askedOfTheNodes = mutableListOf<String>()

    // The switch runs right away, so a test sees it
    private val failover = SendNodeFailover(
        token = monero,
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
            otherNode
        },
        backgroundScope = CoroutineScope(Dispatchers.Unconfined),
        sentTransferIds = {
            if (listFails) throw IOException("wallet is busy")
            if (switches == 0) sentBefore else sentAfter
        },
        lookupTimeMs = 3_000,
        lookupIntervalMs = 1_000,
        now = { time },
        wait = { time += it },
        currentAdapter = { adapter },
        sentOnChain = { hash ->
            askedOfTheNodes.add(hash)
            nodesHaveIt()
        },
    )

    @Test
    fun errorThatIsNotTheNodesIsLeftAlone() = runBlocking {
        assertEquals(Outcome.Unhandled, failover.handle(IOException("not enough money")))
        assertEquals(0, switches)
    }

    @Test
    fun nodeFailingBeforeTheBroadcastMovesTheChain() = runBlocking {
        assertEquals(Outcome.Switched("node-b"), failover.handle(BeforeBroadcast()))
        assertEquals(1, switches)
    }

    // A screen that keeps its send service: the chain is not moved under it. It is still told
    // of a send that may be out, and the chain can be moved once to look for that one
    @Test
    fun nodeFailingBeforeTheBroadcastIsLeftAloneOnAScreenThatDoesNotFollowTheChain() = runBlocking {
        assertEquals(Outcome.Unhandled, failover.handle(BeforeBroadcast(), moveChain = false))
        assertEquals(0, switches)

        assertEquals(Outcome.MaybeSent("the-send"), failover.handle(MaybeBroadcastOf("the-send"), moveChain = false))
        sentAfter = listOf("the-send", "earlier")
        assertEquals(Delivery.Found("the-send"), failover.confirmDelivery("the-send"))
        assertEquals(1, switches)
    }

    @Test
    fun errorStandsWhenThereIsNoOtherNode() = runBlocking {
        otherNode = null

        assertEquals(Outcome.Unhandled, failover.handle(BeforeBroadcast()))
    }

    // The node is changed, and the adapter on the new one is not there when the wait ends.
    // The screen's send service holds the old adapter until the new one has come.
    @Test
    fun switchThatFinishesLateIsHandedOverOnceTheAdapterIsThere() = runBlocking {
        onSwitch = { throw NodeSwitchUnfinishedException("node-b") }

        assertEquals(Outcome.Unhandled, failover.handle(BeforeBroadcast()))
        assertEquals(null, failover.lateSwitch())

        adapter = null // the old one is stopped, the new one is still being built
        assertEquals(null, failover.lateSwitch())

        adapter = "adapter on node-b"
        assertEquals(Outcome.Switched("node-b"), failover.lateSwitch())
        // given once
        assertEquals(null, failover.lateSwitch())
    }

    @Test
    fun noLateSwitchAfterOneThatFinishedInTime() = runBlocking {
        onSwitch = { adapter = "adapter on node-b" }

        assertEquals(Outcome.Switched("node-b"), failover.handle(BeforeBroadcast()))
        assertEquals(null, failover.lateSwitch())
    }

    @Test
    fun noLateSwitchWhenThereWasNoOtherNode() = runBlocking {
        otherNode = null
        failover.handle(BeforeBroadcast())

        adapter = "an adapter rebuilt for another reason"
        assertEquals(null, failover.lateSwitch())
    }

    // The send service holds the adapter that was stopped until it is replaced. A node change
    // whose replacement failed is kept, so that the screen never goes on with the old service

    @Test
    fun nothingToFollowWithoutANodeChange() {
        var replaced = 0

        assertEquals(Adoption.None, failover.adoptPendingSwitch { replaced++ })
        assertEquals(0, replaced)
    }

    @Test
    fun serviceThatCouldNotBeReplacedIsReplacedOnTheNextTry() = runBlocking {
        onSwitch = { adapter = "adapter on node-b" }
        val switched = failover.handle(BeforeBroadcast()) as Outcome.Switched
        val noAdapterYet = IllegalStateException("no adapter for the token")

        assertEquals(noAdapterYet, failover.adopt(switched) { throw noAdapterYet })

        assertEquals(Adoption.Adopted("node-b"), failover.adoptPendingSwitch { })
        // followed once
        assertEquals(Adoption.None, failover.adoptPendingSwitch { })
    }

    @Test
    fun serviceThatStillCannotBeReplacedIsNeverPassedOver() = runBlocking {
        onSwitch = { adapter = "adapter on node-b" }
        val switched = failover.handle(BeforeBroadcast()) as Outcome.Switched
        val noAdapterYet = IllegalStateException("no adapter for the token")
        failover.adopt(switched) { throw noAdapterYet }

        // A send attempt while there is still no adapter: told so again, as often as it is tried
        assertEquals(Adoption.Failed(noAdapterYet), failover.adoptPendingSwitch { throw noAdapterYet })
        assertEquals(Adoption.Failed(noAdapterYet), failover.adoptPendingSwitch { throw noAdapterYet })

        assertEquals(Adoption.Adopted("node-b"), failover.adoptPendingSwitch { })
    }

    @Test
    fun replacedServiceLeavesNothingToFollow() = runBlocking {
        onSwitch = { adapter = "adapter on node-b" }
        val switched = failover.handle(BeforeBroadcast()) as Outcome.Switched

        assertEquals(null, failover.adopt(switched) { })
        assertEquals(Adoption.None, failover.adoptPendingSwitch { })
    }

    // A quote and a swap commit can overlap. The second must not be told that there is
    // nothing to follow while the first is still replacing the service
    @Test
    fun secondCallerWaitsUntilTheServiceIsReplaced() {
        onSwitch = { adapter = "adapter on node-b" }
        val switched = runBlocking { failover.handle(BeforeBroadcast()) } as Outcome.Switched
        failover.adopt(switched) { throw IllegalStateException("no adapter for the token") }

        val replacing = CountDownLatch(1)
        val letItFinish = CountDownLatch(1)
        val events = Collections.synchronizedList(mutableListOf<Any>())

        val first = thread {
            events.add(
                failover.adoptPendingSwitch {
                    replacing.countDown()
                    letItFinish.await()
                    events.add("service replaced")
                }
            )
        }
        replacing.await()
        val second = thread {
            events.add(failover.adoptPendingSwitch { events.add("replaced twice") })
        }

        try {
            // The second caller has got as far as the replacement and is held back there. One
            // that only had not started yet would not be blocked, and one that was let
            // through would have ended
            val deadline = System.currentTimeMillis() + 5_000
            while (second.state != Thread.State.BLOCKED && second.isAlive && System.currentTimeMillis() < deadline) {
                Thread.sleep(5)
            }
            assertEquals(Thread.State.BLOCKED, second.state)
            assertEquals(emptyList<Any>(), events.toList())
        } finally {
            // whatever the assertion says, the first worker is not left waiting
            letItFinish.countDown()
        }
        first.join()
        second.join()

        assertEquals("service replaced", events.first())
        assertEquals(setOf(Adoption.Adopted("node-b"), Adoption.None), events.drop(1).toSet())
    }

    // A quote that another one replaces is cancelled while the chain is being moved. The move
    // goes on to the end, and the send service still has to follow it
    @Test
    fun nodeChangeItsCallerDidNotWaitForIsStillFollowed() = runBlocking {
        val moving = CompletableDeferred<Unit>()
        val moved = CompletableDeferred<String?>()
        val failover = SendNodeFailover(
            token = monero,
            classify = { NodeError(preBroadcast = true) },
            switchNode = {
                moving.complete(Unit)
                moved.await()
            },
            backgroundScope = CoroutineScope(Dispatchers.Unconfined),
        )

        val caller = launch { failover.handle(BeforeBroadcast()) }
        moving.await()
        caller.cancelAndJoin()

        // the chain is still being moved: nothing goes through the old service meanwhile
        val refused = failover.adoptPendingSwitch { fail("no adapter to put a service on yet") } as Adoption.Failed
        assertTrue(refused.error is NodeSwitchInProgressException)

        moved.complete("node-b")
        assertEquals(Adoption.Adopted("node-b"), failover.adoptPendingSwitch { })
        assertEquals(Adoption.None, failover.adoptPendingSwitch { })
    }

    // The move is marked as running before its first step. Asked from inside the move, the
    // screen is told to wait, and not that there is nothing to follow
    @Test
    fun nodeChangeCountsAsRunningFromItsFirstStep() = runBlocking {
        var duringTheMove: Adoption? = null
        lateinit var failover: SendNodeFailover
        failover = SendNodeFailover(
            token = monero,
            classify = { NodeError(preBroadcast = true) },
            switchNode = {
                duringTheMove = failover.adoptPendingSwitch { fail("no adapter to put a service on yet") }
                "node-b"
            },
            backgroundScope = CoroutineScope(Dispatchers.Unconfined),
        )

        val outcome = failover.handle(BeforeBroadcast())

        assertTrue((duringTheMove as Adoption.Failed).error is NodeSwitchInProgressException)
        assertEquals(Outcome.Switched("node-b"), outcome)
    }

    // The hand-over of a late switch is given once. A replacement that fails must not use it up
    @Test
    fun lateSwitchWhoseServiceCannotBeReplacedIsKept() = runBlocking {
        onSwitch = { throw NodeSwitchUnfinishedException("node-b") }
        failover.handle(BeforeBroadcast())
        adapter = "adapter on node-b"
        val failure = IllegalStateException("the factory failed")

        assertEquals(Adoption.Failed(failure), failover.adoptPendingSwitch { throw failure })

        assertEquals(Adoption.Adopted("node-b"), failover.adoptPendingSwitch { })
        assertEquals(Adoption.None, failover.adoptPendingSwitch { })
    }

    // The node was changed and the adapter on the new one has not come yet. The send service
    // holds the adapter that was stopped, so an estimate or a send is refused until it has
    @Test
    fun nothingGoesThroughTheOldServiceWhileTheNewAdapterIsNotThere() = runBlocking {
        onSwitch = { throw NodeSwitchUnfinishedException("node-b") }
        failover.handle(BeforeBroadcast())
        var replaced = 0

        // the old adapter is still the one in place, then it is stopped and gone
        listOf<Any?>("adapter on node-a", null).forEach {
            adapter = it
            val refused = failover.adoptPendingSwitch { replaced++ } as Adoption.Failed
            assertEquals("node-b", (refused.error as NodeSwitchUnfinishedException).nodeName)
        }
        assertEquals(0, replaced)

        adapter = "adapter on node-b"
        assertEquals(Adoption.Adopted("node-b"), failover.adoptPendingSwitch { replaced++ })
        assertEquals(1, replaced)
    }

    // A second node failing too is the user's to see, not a reason to keep hopping
    @Test
    fun chainIsMovedAtMostOncePerScreen() = runBlocking {
        failover.handle(BeforeBroadcast())

        assertEquals(Outcome.Unhandled, failover.handle(BeforeBroadcast()))
        assertEquals(1, switches)
    }

    // Sending again could pay twice, so the screen is only told. The node is changed when the
    // screen asks what became of the send.
    @Test
    fun sendThatMayHaveGoneOutIsNotRetried() = runBlocking {
        assertEquals(Outcome.MaybeSent(), failover.handle(MaybeBroadcast()))
        assertEquals(0, switches)
    }

    @Test
    fun sendThatMayHaveGoneOutCarriesTheTransactionTheChainNamed() = runBlocking {
        assertEquals(Outcome.MaybeSent("the-send"), failover.handle(MaybeBroadcastOf("the-send")))
    }

    // The chain named the transaction: only that one is the send, whatever else is new

    @Test
    fun namedTransferIsFoundByItsId() = runBlocking {
        sentAfter = listOf("the-send", "earlier")

        assertEquals(Delivery.Found("the-send"), failover.confirmDelivery("THE-SEND"))
        assertEquals(1, switches)
    }

    @Test
    fun anotherNewTransferIsNotTakenForTheNamedOne() = runBlocking {
        sentAfter = listOf("another-payment", "earlier")

        assertEquals(Delivery.NotFound("node-b"), failover.confirmDelivery("the-send"))
    }

    // The wallet's list does not move while its node does not answer; another node has it
    @Test
    fun namedTransferANodeHasIsFoundAlthoughTheWalletDoesNotListIt() = runBlocking {
        nodesHaveIt = { true }

        assertEquals(Delivery.Found("the-send"), failover.confirmDelivery("the-send"))
    }

    // The block comes a few seconds after the broadcast, so the nodes are asked again
    @Test
    fun namedTransferIsFoundOnceANodeHasIt() = runBlocking {
        nodesHaveIt = { time >= sendStartedAt + 2_000 }

        assertEquals(Delivery.Found("the-send"), failover.confirmDelivery("the-send"))
        assertEquals(listOf("the-send", "the-send", "the-send"), askedOfTheNodes)
    }

    @Test
    fun namedTransferNoNodeCanBeAskedAboutIsNotFound() = runBlocking {
        nodesHaveIt = { throw IOException("no network") }

        assertEquals(Delivery.NotFound("node-b"), failover.confirmDelivery("the-send"))
    }

    // The list from before the node change is not needed to tell a named transfer apart
    @Test
    fun namedTransferIsFoundAlthoughItWasListedBeforeTheNodeChange() = runBlocking {
        sentBefore = listOf("the-send", "earlier")
        sentAfter = listOf("the-send", "earlier")

        assertEquals(Delivery.Found("the-send"), failover.confirmDelivery("the-send"))
    }

    @Test
    fun namedTransferThatAppearsWhileLookingIsFound() = runBlocking {
        var reads = 0
        val failover = SendNodeFailover(
            token = monero,
            classify = { null },
            switchNode = { "node-b" },
            backgroundScope = CoroutineScope(Dispatchers.Unconfined),
            sentTransferIds = { if (reads++ < 2) listOf("earlier") else listOf("the-send", "earlier") },
            lookupTimeMs = 3_000,
            lookupIntervalMs = 1_000,
            now = { time },
            wait = { time += it },
        )

        assertEquals(Delivery.Found("the-send"), failover.confirmDelivery("the-send"))
    }

    @Test
    fun namedTransferThatIsNotListedIsNotFoundAndNamesTheNewNode() = runBlocking {
        assertEquals(Delivery.NotFound("node-b"), failover.confirmDelivery("the-send"))
        assertEquals(1, switches)
    }

    @Test
    fun namedTransferIsNotFoundWhileTheListCannotBeRead() = runBlocking {
        listFails = true

        assertEquals(Delivery.NotFound("node-b"), failover.confirmDelivery("the-send"))
        assertEquals(1, switches)
    }

    // What counts as a listed transfer that is out. A wallet such as Zcash's lists a
    // transaction from the moment it has built and stored it, before any server took it:
    // that record must not pass for a delivered send
    @Test
    fun onlyTransfersThatAreOutAreLookedThrough() {
        val mined = FakeTransactionRecord("mined", 3, blockHeight = 90)
        val storedOnly = FakeTransactionRecord("stored-only", 2, blockHeight = null)
        val failed = object : TransactionRecord(
            uid = "failed", transactionHash = "failed", transactionIndex = 0, blockHeight = 91,
            confirmationsThreshold = 1, timestamp = 1, failed = true, source = fakeTransactionSource,
        ) {}
        val records = listOf(mined, storedOnly, failed)

        // a wallet that lists what its node told it: everything but the failed one
        assertEquals(listOf("mined", "stored-only"), SendNodeFailover.idsOfTransfersThatAreOut(records) { true })
        // a wallet that lists its own copies too: only what a block holds
        assertEquals(listOf("mined"), SendNodeFailover.idsOfTransfersThatAreOut(records) { it.blockHeight != null })
    }

    // The chain did not name the transaction. Amount and time would be all there is to go by,
    // and another payment of the same amount, made elsewhere a moment before, would pass for
    // the send. So nothing the wallet lists is taken for it

    @Test
    fun transferTheChainDidNotNameIsNeverTakenForOneTheWalletLists() = runBlocking {
        sentAfter = listOf("a-new-transfer", "earlier")
        nodesHaveIt = { true }

        assertEquals(Delivery.NotFound(null), failover.confirmDelivery())
        assertEquals(emptyList<String>(), askedOfTheNodes)
    }

    // The node that left the send open is still left, so the wallet syncs and shows what
    // happened; the screen does not say that the transfer was not found there
    @Test
    fun chainIsStillMovedForATransferTheChainDidNotName() = runBlocking {
        assertEquals(Delivery.NotFound(null), failover.confirmDelivery())
        assertEquals(1, switches)
    }

    // A transfer of several transactions, the first taken and a later one refused. The first
    // is in the wallet's list and is still not the transfer: it must never be reported as sent
    @Test
    fun partlySentTransferIsNeverFound() = runBlocking {
        sentAfter = listOf("the-send", "earlier")

        val outcome = failover.handle(PartlyBroadcast()) as Outcome.MaybeSent
        val delivery = failover.confirmDelivery(outcome.transactionHash, outcome.partlySent)

        assertEquals(Outcome.MaybeSent(transactionHash = null, partlySent = true), outcome)
        assertEquals(Delivery.NotFound(null), delivery)
        // its node took what it was given: the chain is not moved, and no node is asked
        assertEquals(0, switches)
        assertEquals(emptyList<String>(), askedOfTheNodes)
    }

    @Test
    fun deliveryIsLookedForOnTheSameNodeWhenThereIsNoOther() = runBlocking {
        otherNode = null
        sentAfter = listOf("the-send", "earlier")

        assertEquals(Delivery.Found("the-send"), failover.confirmDelivery("the-send"))
    }

    @Test
    fun notFoundNamesNoNodeWhenThereIsNoOther() = runBlocking {
        otherNode = null

        assertEquals(Delivery.NotFound(null), failover.confirmDelivery("the-send"))
    }

    // The chain was already moved once on this screen, before the send
    @Test
    fun chainIsNotMovedASecondTimeToLookForTheSend() = runBlocking {
        failover.handle(BeforeBroadcast())

        assertEquals(Delivery.NotFound(null), failover.confirmDelivery("the-send"))
        assertEquals(1, switches)
    }

    @Test
    fun failedSwitchLeavesTheErrorAsItIs() = runBlocking {
        onSwitch = { throw IllegalStateException("adapter is null") }

        assertEquals(Outcome.Unhandled, failover.handle(BeforeBroadcast()))
    }

    @Test
    fun failedSwitchStillLooksForTheSend() = runBlocking {
        onSwitch = { throw IOException("no network") }
        sentAfter = listOf("the-send", "earlier")

        assertEquals(Delivery.Found("the-send"), failover.confirmDelivery("the-send"))
    }

    // The user left the screen while the chain was being moved
    @Test
    fun cancellationIsNotSwallowed() = runBlocking {
        onSwitch = { throw CancellationException("screen closed") }

        try {
            failover.handle(BeforeBroadcast())
            fail("expected the cancellation")
        } catch (e: CancellationException) {
            assertEquals("screen closed", e.message)
        }
    }

    // A chain whose kit goes through its nodes by itself has no node to be moved to
    @Test
    fun screenSaysNothingWhileAChainThatIsNotMovedIsAskedDirectly() {
        val noSwitch = SendNodeFailover(
            token = monero,
            classify = { null },
            switchNode = { null },
            backgroundScope = CoroutineScope(Dispatchers.Unconfined),
            switchesNode = false,
        )

        assertEquals(null, noSwitch.checkingText)
        assertEquals(R.string.Send_MaybeSent_Checking, failover.checkingText)
    }
}
