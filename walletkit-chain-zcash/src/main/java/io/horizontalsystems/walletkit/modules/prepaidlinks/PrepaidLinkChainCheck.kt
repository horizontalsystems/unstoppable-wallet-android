package io.horizontalsystems.walletkit.modules.prepaidlinks

import cash.z.ecc.android.sdk.GiftCardRedeemer
import cash.z.ecc.android.sdk.model.GiftCard
import io.horizontalsystems.walletkit.chain.zcash.toLightWalletEndpoint
import io.horizontalsystems.walletkit.core.App
import io.horizontalsystems.walletkit.core.hexToByteArray
import io.horizontalsystems.walletkit.core.toRawHexString
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import timber.log.Timber

/** What the chain shows in a link's wallet, the same for its creator and anyone holding the code. */
enum class PrepaidLinkChainStatus {
    // Funds have arrived and are still confirming.
    Confirming,

    // Spendable funds are waiting to be redeemed.
    Ready,

    // A pending, unmined transaction is spending the funds.
    Redeeming,

    // Funds were seen in the link's wallet earlier and it is empty now.
    Redeemed,

    // The wallet is empty and no funds were ever seen in it.
    NoFunds,
}

internal object PrepaidLinkChainCheck {

    /**
     * Re-reads the chain for the user's links while a screen shows them, one wallet at a time.
     * The first pass covers every link not yet redeemed; later passes only those still moving.
     */
    suspend fun watchAll(store: PrepaidLinkStore) {
        withContext(Dispatchers.IO) { PrepaidLinkWallet.eraseLeftovers(App.instance) }
        var firstPass = true
        while (true) {
            withContext(Dispatchers.IO) {
                attempt { PrepaidLinkCoinPayment.refresh(store) }
                store.all()
            }
                .filter { !it.archived && it.chainStatus != PrepaidLinkChainStatus.Redeemed && (firstPass || keepsChecking(it)) }
                .forEach { refresh(store, it.id) }
            firstPass = false
            watchListRedemptions(store)
        }
    }

    /** Until the next block, marks any ready link that a pending, not yet confirmed transaction redeems. */
    private suspend fun watchListRedemptions(store: PrepaidLinkStore) {
        val deadline = System.currentTimeMillis() + PrepaidLinkConfirmations.RECHECK_MS
        var watching = withContext(Dispatchers.IO) { store.all() }
            .filter { it.chainStatus == PrepaidLinkChainStatus.Ready && !it.nullifiers.isNullOrEmpty() }
            .associate { record -> record.id to record.nullifiers.orEmpty().map(String::hexToByteArray) }
        while (watching.isNotEmpty() && System.currentTimeMillis() < deadline) {
            val id = PrepaidLinkMempool.linkBeingRedeemed(
                App.instance,
                App.zcashEndpointManager.currentEndpoint.toLightWalletEndpoint(),
                App.localStorage.torEnabled,
                watching,
                deadline - System.currentTimeMillis(),
            ) ?: break
            withContext(Dispatchers.IO) {
                attempt { store.update(id) { it.copy(chainStatus = afterWatch(it.chainStatus, true)) } }
            }
            watching = watching - id
        }
        delay((deadline - System.currentTimeMillis()).coerceAtLeast(0))
    }

    /**
     * Follows one link while its page is open: a scan each block until it is redeemed, and while
     * its funds wait, a watch of pending transactions in place of the pause between scans.
     */
    suspend fun watchOne(store: PrepaidLinkStore, id: String, onChecking: (Boolean) -> Unit) {
        while (true) {
            // The list's check of another link holds the wallet for seconds; this page waits its turn.
            if (PrepaidLinkWallet.lock.isLocked) {
                delay(LOCK_RETRY_MS)
                continue
            }
            onChecking(true)
            withContext(Dispatchers.IO) { attempt { PrepaidLinkCoinPayment.refresh(store) } }
            val record = refresh(store, id)
            onChecking(false)
            if (record == null || record.chainStatus == PrepaidLinkChainStatus.Redeemed) return
            val watched = record.chainStatus == PrepaidLinkChainStatus.Ready &&
                watchRedemption(store, id, PrepaidLinkConfirmations.RECHECK_MS) != null
            if (!watched) delay(PrepaidLinkConfirmations.RECHECK_MS)
        }
    }

    /**
     * Scans the link's wallet and saves what it holds, or returns the record unchanged when the
     * check cannot run now. Funds seen on chain also settle a link whose payment had no clear outcome.
     */
    suspend fun refresh(store: PrepaidLinkStore, id: String): PrepaidLinkRecord? = withContext(Dispatchers.IO) {
        val record = store.get(id) ?: return@withContext null
        // A redeem screen holds the link wallet; the background check skips its turn. A link with no
        // CrossPay order can hold nothing, and an empty wallet is the slowest to scan.
        if (record.state == PrepaidLinkState.Created || !PrepaidLinkWallet.lock.tryLock()) return@withContext record
        val scan = try {
            scan(record.link)
        } finally {
            PrepaidLinkWallet.lock.unlock()
        } ?: return@withContext record
        attempt { store.update(id) { applyScan(it, scan) } }
        // Saved first, so a slow look at pending transactions never holds the chain status back.
        if (scan.status is GiftCardRedeemer.Status.Ready) watchRedemption(store, id, PrepaidLinkMempool.QUICK_LOOK_MS)
        store.get(id)
    }

    /**
     * Watches pending transactions for up to [timeoutMs] for one redeeming the link, and saves
     * Redeeming, or Ready again once a reported redemption is gone. Null when the watch cannot run.
     */
    suspend fun watchRedemption(store: PrepaidLinkStore, id: String, timeoutMs: Long): Boolean? {
        val nullifiers = withContext(Dispatchers.IO) { store.get(id) }?.nullifiers.orEmpty().map(String::hexToByteArray)
        val found = PrepaidLinkMempool.spendPending(
            App.instance,
            App.zcashEndpointManager.currentEndpoint.toLightWalletEndpoint(),
            App.localStorage.torEnabled,
            nullifiers,
            timeoutMs,
        )
        withContext(Dispatchers.IO) {
            attempt { store.update(id) { it.copy(chainStatus = afterWatch(it.chainStatus, found)) } }
        }
        return found
    }

    internal class Scan(
        val status: GiftCardRedeemer.Status,
        val confirmations: Int?,
        val nullifiers: List<ByteArray>,
        val blockSeconds: Int? = null,
        // A mined transaction spent the link's notes.
        val spentOnChain: Boolean = false,
    )

    private suspend fun scan(link: String): Scan? {
        var card: GiftCard? = null
        var redeemer: GiftCardRedeemer? = null
        return try {
            runCatching {
                card = GiftCard.parse(link)
                val opened = PrepaidLinkWallet.openRedeemer(
                    App.instance,
                    checkNotNull(card),
                    App.zcashEndpointManager.currentEndpoint.toLightWalletEndpoint(),
                    App.localStorage.torEnabled,
                )
                redeemer = opened
                Scan(
                    status = opened.check(),
                    confirmations = PrepaidLinkConfirmations.read(App.instance, opened.alias, PREPAID_LINK_NETWORK),
                    nullifiers = PrepaidLinkMempool.nullifiers(App.instance, opened.alias, PREPAID_LINK_NETWORK),
                    blockSeconds = PrepaidLinkConfirmations.blockSeconds(App.instance, opened.alias, PREPAID_LINK_NETWORK),
                    spentOnChain = PrepaidLinkMempool.spentOnChain(App.instance, opened.alias, PREPAID_LINK_NETWORK),
                )
            }.onFailure {
                if (it is CancellationException) throw it
                // The link spends the funds, so only the error type is logged.
                Timber.w("Prepaid link chain check failed: %s", it::class.java.simpleName)
            }.getOrNull()
        } finally {
            withContext(NonCancellable) {
                runCatching { redeemer?.close() }
                card?.wipe()
            }
        }
    }
}

/**
 * The record after a scan. Only a mined spend of the link's notes makes it redeemed; an empty
 * wallet that held funds may just be behind, so it keeps its last status and is checked again.
 * A redemption already spotted stays until the pending transaction watch or a mined block settles it.
 */
internal fun applyScan(current: PrepaidLinkRecord, scan: PrepaidLinkChainCheck.Scan): PrepaidLinkRecord {
    val status = scan.status
    val fundsSeen = current.fundsSeen || scan.nullifiers.isNotEmpty() ||
        status is GiftCardRedeemer.Status.Ready || status is GiftCardRedeemer.Status.Pending
    val chainStatus = when {
        status is GiftCardRedeemer.Status.Ready && current.chainStatus == PrepaidLinkChainStatus.Redeeming ->
            PrepaidLinkChainStatus.Redeeming
        status is GiftCardRedeemer.Status.Ready -> PrepaidLinkChainStatus.Ready
        status is GiftCardRedeemer.Status.Pending -> PrepaidLinkChainStatus.Confirming
        scan.spentOnChain -> PrepaidLinkChainStatus.Redeemed
        fundsSeen -> current.chainStatus?.takeUnless { it == PrepaidLinkChainStatus.NoFunds } ?: PrepaidLinkChainStatus.Confirming
        else -> PrepaidLinkChainStatus.NoFunds
    }
    return current.copy(
        state = if (fundsSeen) PrepaidLinkState.Funded else current.state,
        chainStatus = chainStatus,
        chainConfirmations = scan.confirmations.takeIf { chainStatus == PrepaidLinkChainStatus.Confirming },
        chainBlockSeconds = scan.blockSeconds ?: current.chainBlockSeconds,
        fundsSeen = fundsSeen,
        nullifiers = scan.nullifiers.map(ByteArray::toRawHexString).ifEmpty { current.nullifiers },
    )
}

/**
 * Only a link waiting to be redeemed moves between ready and redeeming; a mined result stays. A
 * watch that cannot run, with Tor on or a failing server, clears a redemption it can't confirm.
 */
internal fun afterWatch(current: PrepaidLinkChainStatus?, redemptionPending: Boolean?): PrepaidLinkChainStatus? = when {
    current == PrepaidLinkChainStatus.Ready && redemptionPending == true -> PrepaidLinkChainStatus.Redeeming
    current == PrepaidLinkChainStatus.Redeeming && redemptionPending != true -> PrepaidLinkChainStatus.Ready
    else -> current
}

/**
 * Whether the list's repeated checks scan [record]. A redeemed link stays redeemed. An empty link is
 * slow to scan, so it is rescanned only while its payment may still be mined.
 */
internal fun keepsChecking(record: PrepaidLinkRecord, now: Long = System.currentTimeMillis()): Boolean = when {
    record.chainStatus == PrepaidLinkChainStatus.Redeemed -> false
    record.state == PrepaidLinkState.NotSent || record.state == PrepaidLinkState.Created -> false
    record.chainStatus == PrepaidLinkChainStatus.NoFunds || record.chainStatus == null -> paymentMayArrive(record, now)
    else -> true
}

/** Whether [record]'s funding may still be mined: it left less than a transaction's expiry ago, with a margin. */
internal fun paymentMayArrive(record: PrepaidLinkRecord, now: Long = System.currentTimeMillis()): Boolean =
    now - (record.paidAt ?: record.createdAt) < FUNDING_WINDOW_MS

/**
 * A link paid, or maybe paid, with ZEC whose funds never reached its wallet within the window. A
 * CrossPay link follows its order's status instead.
 */
internal fun paymentMissing(record: PrepaidLinkRecord, now: Long = System.currentTimeMillis()): Boolean =
    record.state in ZEC_PAYMENT_STATES && !record.fundsSeen && !paymentMayArrive(record, now)

private val ZEC_PAYMENT_STATES = setOf(PrepaidLinkState.Sending, PrepaidLinkState.Funded)

// A Zcash transaction expires 40 blocks after it is made, about 50 minutes.
private const val FUNDING_WINDOW_MS = 2 * 60 * 60 * 1000L

private const val LOCK_RETRY_MS = 3_000L
