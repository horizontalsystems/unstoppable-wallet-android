package io.horizontalsystems.walletkit.modules.send

import io.horizontalsystems.marketkit.models.Blockchain
import io.horizontalsystems.marketkit.models.BlockchainType
import io.horizontalsystems.marketkit.models.Coin
import io.horizontalsystems.marketkit.models.Token
import io.horizontalsystems.marketkit.models.TokenType
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.core.chain.NodeError
import io.horizontalsystems.walletkit.core.chain.NodeSwitchUnfinishedException
import io.horizontalsystems.walletkit.modules.send.SendNodeFailover.Adoption
import io.horizontalsystems.walletkit.modules.send.SendNodeFailover.Delivery
import io.horizontalsystems.walletkit.modules.send.SendNodeFailover.Outcome
import io.horizontalsystems.walletkit.modules.send.SendNodeFailover.SentTransfer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException
import java.util.Collections
import java.util.concurrent.CountDownLatch
import kotlin.concurrent.thread
import java.math.BigDecimal

class SendNodeFailoverTest {

    private val monero = Token(Coin("monero", "Monero", "XMR"), Blockchain(BlockchainType.Monero, "Monero", null), TokenType.Native, 12)

    private class BeforeBroadcast : Exception("node is unreachable")
    private class MaybeBroadcast : Exception("no answer to the broadcast")
    private class MaybeBroadcastOf(val hash: String) : Exception("no answer to the broadcast of $hash")
    private class PartlyBroadcast : Exception("the second transaction was refused")

    private var otherNode: String? = "node-b"
    private var switches = 0
    private var onSwitch: () -> Unit = {}

    // What the wallet lists as sent: one list before the node is changed, one after
    private val sendStartedAt = 1_000_000_000L
    private val earlier = SentTransfer("earlier", BigDecimal("2"), sendStartedAt / 1000 - 3_600)
    private val theSend = SentTransfer("the-send", BigDecimal("1.5"), sendStartedAt / 1000 + 5)
    private var sentBefore: List<SentTransfer> = listOf(earlier)
    private var sentAfter: List<SentTransfer> = listOf(earlier)
    private var listFails = false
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
        sentTransfers = {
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

        // the second caller is held back while the first replaces the service
        second.join(300)
        assertEquals(emptyList<Any>(), events.toList())

        letItFinish.countDown()
        first.join()
        second.join()

        assertEquals("service replaced", events.first())
        assertEquals(setOf(Adoption.Adopted("node-b"), Adoption.None), events.drop(1).toSet())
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
    fun namedTransferIsFoundByItsIdWhateverAmountTheWalletLists() = runBlocking {
        sentAfter = listOf(theSend, earlier)

        val delivery = failover.confirmDelivery(BigDecimal("9"), sendStartedAt, transactionHash = "THE-SEND")

        assertEquals(Delivery.Found("the-send"), delivery)
    }

    @Test
    fun anotherNewTransferOfTheSameAmountIsNotTakenForTheNamedOne() = runBlocking {
        sentAfter = listOf(SentTransfer("another-payment", BigDecimal("1.5"), sendStartedAt / 1000 + 5), earlier)

        val delivery = failover.confirmDelivery(BigDecimal("1.5"), sendStartedAt, transactionHash = "the-send")

        assertEquals(Delivery.NotFound("node-b"), delivery)
    }

    // The wallet's list does not move while its node does not answer; another node has it
    @Test
    fun namedTransferANodeHasIsFoundAlthoughTheWalletDoesNotListIt() = runBlocking {
        nodesHaveIt = { true }

        val delivery = failover.confirmDelivery(BigDecimal("1.5"), sendStartedAt, transactionHash = "the-send")

        assertEquals(Delivery.Found("the-send"), delivery)
    }

    // The block comes a few seconds after the broadcast, so the nodes are asked again
    @Test
    fun namedTransferIsFoundOnceANodeHasIt() = runBlocking {
        nodesHaveIt = { time >= sendStartedAt + 2_000 }

        val delivery = failover.confirmDelivery(BigDecimal("1.5"), sendStartedAt, transactionHash = "the-send")

        assertEquals(Delivery.Found("the-send"), delivery)
        assertEquals(listOf("the-send", "the-send", "the-send"), askedOfTheNodes)
    }

    @Test
    fun namedTransferNoNodeCanBeAskedAboutIsNotFound() = runBlocking {
        nodesHaveIt = { throw IOException("no network") }

        val delivery = failover.confirmDelivery(BigDecimal("1.5"), sendStartedAt, transactionHash = "the-send")

        assertEquals(Delivery.NotFound("node-b"), delivery)
    }

    // Without an id there is nothing to ask a node for
    @Test
    fun transferTheChainDidNotNameIsNotAskedOfTheNodes() = runBlocking {
        nodesHaveIt = { true }

        assertEquals(Delivery.NotFound("node-b"), failover.confirmDelivery(BigDecimal("1.5"), sendStartedAt))
        assertEquals(emptyList<String>(), askedOfTheNodes)
    }

    // A transfer of several transactions, the first taken and a later one refused. The first
    // is in the wallet's list, as a new transfer of the right amount, and is still not the
    // transfer: it must never be reported as sent
    @Test
    fun partlySentTransferIsNeverFound() = runBlocking {
        sentAfter = listOf(theSend, earlier)
        sentBefore = listOf(earlier)

        val outcome = failover.handle(PartlyBroadcast()) as Outcome.MaybeSent
        val delivery = failover.confirmDelivery(BigDecimal("1.5"), sendStartedAt, partlySent = outcome.partlySent)

        assertEquals(Outcome.MaybeSent(transactionHash = null, partlySent = true), outcome)
        assertEquals(Delivery.NotFound(null), delivery)
        // its node took what it was given: the chain is not moved, and no node is asked
        assertEquals(0, switches)
        assertEquals(emptyList<String>(), askedOfTheNodes)
    }

    // The id is enough: the list from before the node change is not needed to tell it apart
    @Test
    fun namedTransferIsFoundAlthoughItWasListedBeforeTheNodeChange() = runBlocking {
        sentBefore = listOf(theSend, earlier)
        sentAfter = listOf(theSend, earlier)

        val delivery = failover.confirmDelivery(BigDecimal("1.5"), sendStartedAt, transactionHash = "the-send")

        assertEquals(Delivery.Found("the-send"), delivery)
    }

    @Test
    fun transferListedOnTheNewNodeIsFound() = runBlocking {
        sentAfter = listOf(theSend, earlier)

        assertEquals(Delivery.Found("the-send"), failover.confirmDelivery(BigDecimal("1.50"), sendStartedAt))
        assertEquals(1, switches)
    }

    @Test
    fun transferThatAppearsWhileLookingIsFound() = runBlocking {
        var reads = 0
        val failover = SendNodeFailover(
            token = monero,
            classify = { null },
            switchNode = { "node-b" },
            backgroundScope = CoroutineScope(Dispatchers.Unconfined),
            sentTransfers = { if (reads++ < 3) listOf(earlier) else listOf(theSend, earlier) },
            lookupTimeMs = 3_000,
            lookupIntervalMs = 1_000,
            now = { time },
            wait = { time += it },
        )

        assertEquals(Delivery.Found("the-send"), failover.confirmDelivery(BigDecimal("1.5"), sendStartedAt))
    }

    @Test
    fun transferThatIsNotListedIsNotFoundAndNamesTheNewNode() = runBlocking {
        assertEquals(Delivery.NotFound("node-b"), failover.confirmDelivery(BigDecimal("1.5"), sendStartedAt))
        assertEquals(1, switches)
    }

    @Test
    fun transferListedBeforeTheNodeChangeIsNotTakenForTheSend() = runBlocking {
        sentBefore = listOf(theSend, earlier)
        sentAfter = listOf(theSend, earlier)

        assertEquals(Delivery.NotFound("node-b"), failover.confirmDelivery(BigDecimal("1.5"), sendStartedAt))
    }

    @Test
    fun transferOfAnotherAmountIsNotTakenForTheSend() = runBlocking {
        sentAfter = listOf(theSend.copy(amount = BigDecimal("1.49")), earlier)

        assertEquals(Delivery.NotFound("node-b"), failover.confirmDelivery(BigDecimal("1.5"), sendStartedAt))
    }

    // A wallet that did not record the send itself may list it with the amount of its change
    @Test
    fun transferToSelfIsFoundWhateverAmountTheWalletLists() = runBlocking {
        sentAfter = listOf(theSend.copy(amount = BigDecimal("1.5099"), toSelf = true), earlier)

        assertEquals(
            Delivery.Found("the-send"),
            failover.confirmDelivery(BigDecimal("1.5"), sendStartedAt, toSelf = true),
        )
    }

    @Test
    fun transferToSelfOfAnotherAmountIsNotTakenForASendToSomeoneElse() = runBlocking {
        sentAfter = listOf(theSend.copy(amount = BigDecimal("1.5099"), toSelf = true), earlier)

        assertEquals(Delivery.NotFound("node-b"), failover.confirmDelivery(BigDecimal("1.5"), sendStartedAt))
    }

    @Test
    fun transferToSomeoneElseOfAnotherAmountIsNotTakenForASendToSelf() = runBlocking {
        sentAfter = listOf(theSend.copy(amount = BigDecimal("1.5099")), earlier)

        assertEquals(
            Delivery.NotFound("node-b"),
            failover.confirmDelivery(BigDecimal("1.5"), sendStartedAt, toSelf = true),
        )
    }

    // An old transfer the wallet only now lists, as after a resync
    @Test
    fun transferFromLongBeforeTheSendIsNotTakenForIt() = runBlocking {
        sentAfter = listOf(theSend.copy(timestamp = sendStartedAt / 1000 - 3_600), earlier)

        assertEquals(Delivery.NotFound("node-b"), failover.confirmDelivery(BigDecimal("1.5"), sendStartedAt))
    }

    // A transfer in a block carries the block's time, which can be a little behind
    @Test
    fun transferTimedShortlyBeforeTheSendIsFound() = runBlocking {
        sentAfter = listOf(theSend.copy(timestamp = sendStartedAt / 1000 - 120), earlier)

        assertEquals(Delivery.Found("the-send"), failover.confirmDelivery(BigDecimal("1.5"), sendStartedAt))
    }

    // Without the list from before, an older transfer cannot be told from the send
    @Test
    fun nothingIsFoundWhenTheListCannotBeReadBeforehand() = runBlocking {
        listFails = true

        assertEquals(Delivery.NotFound("node-b"), failover.confirmDelivery(BigDecimal("1.5"), sendStartedAt))
        assertEquals(1, switches)
    }

    @Test
    fun deliveryIsLookedForOnTheSameNodeWhenThereIsNoOther() = runBlocking {
        otherNode = null
        sentAfter = listOf(theSend, earlier)

        assertEquals(Delivery.Found("the-send"), failover.confirmDelivery(BigDecimal("1.5"), sendStartedAt))
    }

    @Test
    fun notFoundNamesNoNodeWhenThereIsNoOther() = runBlocking {
        otherNode = null

        assertEquals(Delivery.NotFound(null), failover.confirmDelivery(BigDecimal("1.5"), sendStartedAt))
    }

    // The chain was already moved once on this screen, before the send
    @Test
    fun chainIsNotMovedASecondTimeToLookForTheSend() = runBlocking {
        failover.handle(BeforeBroadcast())

        assertEquals(Delivery.NotFound(null), failover.confirmDelivery(BigDecimal("1.5"), sendStartedAt))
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

        assertEquals(Delivery.NotFound(null), failover.confirmDelivery(BigDecimal("1.5"), sendStartedAt))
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
