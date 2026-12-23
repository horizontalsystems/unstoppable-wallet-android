package io.horizontalsystems.walletkit.core.adapters.zcash

import io.horizontalsystems.walletkit.entities.transactionrecords.zcash.ShieldDirection
import cash.z.ecc.android.sdk.model.AccountUuid
import cash.z.ecc.android.sdk.model.FirstClassByteArray
import cash.z.ecc.android.sdk.model.TransactionOutput
import cash.z.ecc.android.sdk.model.TransactionOverview
import cash.z.ecc.android.sdk.model.TransactionPool
import cash.z.ecc.android.sdk.model.TransactionRecipient
import cash.z.ecc.android.sdk.model.TransactionState
import cash.z.ecc.android.sdk.model.Zatoshi
import java.util.Date

class ZcashTransaction : Comparable<ZcashTransaction> {
    val rawId: FirstClassByteArray
    val transactionHash: ByteArray
    val transactionIndex: Int
    val recipients: List<TransactionRecipient>?

    /**
     * Whom the transaction paid. The SDK lists the change a payment sends back to the wallet's
     * post-quantum address among the recipients, so another recipient is named when there is
     * one.
     */
    val recipientAddress: String?
    val expiryHeight: Int?
    val minedHeight: Long?
    val timestamp: Long
    val value: Zatoshi
    val feePaid: Zatoshi?
    val memo: String?
    val failed: Boolean
    val isIncoming: Boolean
    val shieldDirection: ShieldDirection?
    val sentToSelf: Boolean

    constructor(
        accountId: AccountUuid,
        confirmedTransaction: TransactionOverview,
        recipients: List<TransactionRecipient>?,
        memo: String?,
        isIronwoodMigration: Boolean,
        outputs: List<TransactionOutput>,
        // The SDK's block time, or one resolved from the mined height when the SDK has none
        // yet (a transaction found ahead of the scan, see ZcashBlockTimeResolver).
        blockTimeEpochSeconds: Long? = confirmedTransaction.blockTimeEpochSeconds,
    ) {
        confirmedTransaction.let {
            // Unshielding is a self-transfer with a transparent output; a shielded
            // self-transfer is a migration only when its txid was recorded at broadcast,
            // otherwise it is an ordinary send to own address. A recorded migration txid
            // classifies on its own: after the transaction is mined and re-scanned from
            // the chain, recipients are no longer reported as the wallet's own account,
            // so the internal-transaction heuristic stops matching.
            val kind = ZcashTransactionKind.of(
                isSent = it.isSentTransaction,
                isShielding = it.isShielding,
                isIronwoodMigration = isIronwoodMigration,
                totalSpent = it.totalSpent.value,
                totalReceived = it.totalReceived.value,
                netValue = it.netValue.value,
                postQuantumReceived = it.tpqReceived?.value,
                ownRecipientsOnly = !recipients.isNullOrEmpty() &&
                    recipients.all { recipient -> recipient.accountUuid == accountId },
                hasTransparentOutput = outputs.any { output -> output.pool == TransactionPool.TRANSPARENT },
            )
            shieldDirection = kind.shieldDirection
            sentToSelf = kind.sentToSelf
            value = Zatoshi(kind.value)
            feePaid = it.feePaid

            rawId = it.txId.value
            transactionHash = it.txId.value.byteArray
            transactionIndex = it.index?.toInt() ?: -1
            this.recipients = recipients
            recipientAddress = zcashRecipientAddress(
                recipients.orEmpty().map { recipient ->
                    recipient.addressValue to (recipient.accountUuid == accountId)
                }
            )
            expiryHeight = it.expiryHeight?.value?.toInt()
            minedHeight = it.minedHeight?.value
            timestamp = blockTimeEpochSeconds ?: when (it.transactionState) {
                TransactionState.Pending -> Date().time / 1000
                else -> 0
            }
            this.memo = memo
            failed = false
            isIncoming = !it.isSentTransaction
        }
    }

    override fun equals(other: Any?): Boolean {
        return other is ZcashTransaction &&
                other.transactionHash.contentEquals(transactionHash)
    }

    override fun hashCode(): Int {
        return transactionHash.hashCode()
    }

    override fun compareTo(other: ZcashTransaction): Int = when {
        transactionHash.contentEquals(other.transactionHash) -> 0
        timestamp == other.timestamp -> transactionIndex.compareTo(other.transactionIndex)
        else -> timestamp.compareTo(other.timestamp)
    }

    //taken from here
    //https://github.com/zcash/zcash-android-wallet/blob/371c5ef36517cab868e5345dcc8ac7517560987f/app/src/main/java/cash/z/ecc/android/ui/util/MemoUtil.kt#L24-L33
    private fun ByteArray?.toUtf8Memo(): String {
        return if (this == null || this.isEmpty() || this[0] >= 0xF5) ""
        else
            try {
                // trim empty and "replacement characters" for codes that can't be represented in unicode
                String(this, charset("UTF-8")).trim('\u0000', '\uFFFD')
            } catch (t: Throwable) {
                "Unable to parse memo."
            }
    }

}

/** How the history shows a transaction: its row type and the amount on it, in zatoshi. */
internal data class ZcashTransactionKind(
    val shieldDirection: ShieldDirection?,
    val sentToSelf: Boolean,
    val value: Long,
) {
    companion object {
        /**
         * @param postQuantumReceived what the transaction paid to the wallet's own post-quantum
         * address, change included, or null
         * @param ownRecipientsOnly whether every recipient the SDK reports is the wallet itself
         */
        @Suppress("LongParameterList")
        fun of(
            isSent: Boolean,
            isShielding: Boolean,
            isIronwoodMigration: Boolean,
            totalSpent: Long,
            totalReceived: Long,
            netValue: Long,
            postQuantumReceived: Long?,
            ownRecipientsOnly: Boolean,
            hasTransparentOutput: Boolean,
        ): ZcashTransactionKind {
            val sentToOwn = isSent && ownRecipientsOnly
            val internalTransaction = sentToOwn && totalSpent > 0 && totalReceived > 0

            // A move of the wallet's funds to its own post-quantum address. What arrived there
            // is the amount; the rest of what the wallet received is shielded change, so the
            // total received would show the whole balance as moved. Change at the post-quantum
            // address of a payment to someone else is not a move: it has another recipient.
            val ownTransfer = sentToOwn && !isShielding && !isIronwoodMigration
            val postQuantumMoved = postQuantumReceived?.takeIf { it > 0 && ownTransfer }

            val shieldDirection = shieldDirection(
                isShielding = isShielding,
                isIronwoodMigration = isIronwoodMigration,
                unshields = postQuantumMoved != null || (internalTransaction && hasTransparentOutput),
            )
            // Neither a shielding, a migration, a move nor a transfer within the wallet.
            if (shieldDirection == null && !internalTransaction) {
                return ZcashTransactionKind(shieldDirection = null, sentToSelf = false, value = netValue)
            }
            return ZcashTransactionKind(
                shieldDirection = shieldDirection,
                sentToSelf = shieldDirection == null,
                value = postQuantumMoved ?: totalReceived,
            )
        }

        private fun shieldDirection(
            isShielding: Boolean,
            isIronwoodMigration: Boolean,
            unshields: Boolean,
        ): ShieldDirection? = when {
            isShielding -> ShieldDirection.Shield
            isIronwoodMigration -> ShieldDirection.MigrateToIronwood
            unshields -> ShieldDirection.Unshield
            else -> null
        }
    }
}

/**
 * Whom a transaction paid, of [recipients] as pairs of an address and whether it is the
 * wallet's own. The SDK lists the change a payment sends back to the wallet's post-quantum
 * address among the recipients, so another recipient is named when there is one.
 */
internal fun zcashRecipientAddress(recipients: List<Pair<String?, Boolean>>): String? =
    (recipients.firstOrNull { (_, own) -> !own } ?: recipients.firstOrNull())?.first
