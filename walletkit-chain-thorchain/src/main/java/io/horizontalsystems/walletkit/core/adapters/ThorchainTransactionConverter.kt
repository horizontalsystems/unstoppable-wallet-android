package io.horizontalsystems.walletkit.core.adapters

import io.horizontalsystems.walletkit.core.ICoinManager
import io.horizontalsystems.walletkit.entities.TransactionValue
import io.horizontalsystems.walletkit.entities.transactionrecords.thorchain.ThorchainBondTransactionRecord
import io.horizontalsystems.walletkit.entities.transactionrecords.thorchain.ThorchainIncomingTransactionRecord
import io.horizontalsystems.walletkit.entities.transactionrecords.thorchain.ThorchainOutgoingTransactionRecord
import io.horizontalsystems.walletkit.entities.transactionrecords.thorchain.ThorchainTransactionRecord
import io.horizontalsystems.walletkit.core.managers.thorchainAssetType
import io.horizontalsystems.walletkit.core.providers.RunebondConfig
import io.horizontalsystems.walletkit.core.providers.RunebondMemo
import io.horizontalsystems.walletkit.modules.transactions.TransactionSource
import io.horizontalsystems.marketkit.models.BlockchainType
import io.horizontalsystems.marketkit.models.Token
import io.horizontalsystems.marketkit.models.TokenQuery
import io.horizontalsystems.thorchainkit.models.CoinTransfer
import io.horizontalsystems.thorchainkit.models.Transaction
import io.horizontalsystems.thorchainkit.network.Network
import io.horizontalsystems.thorchainkit.transaction.BondMemo
import java.math.BigInteger

class ThorchainTransactionConverter(
    private val coinManager: ICoinManager,
    private val source: TransactionSource,
    private val userAddress: String,
    private val baseToken: Token,
    private val blockchainType: BlockchainType,
    private val network: Network,
) {

    // Midgard action semantics: `incoming` transfers enter the action (spent by their
    // address), `outgoing` transfers leave it (received by their address). One action
    // can carry the user on BOTH sides with different assets — a swap spends RUNE and
    // delivers TCY in the same action — so every user-side transfer becomes its own
    // record; a single-record conversion would drop the received asset entirely.
    fun convert(transaction: Transaction): List<ThorchainTransactionRecord> {
        val failed = transaction.isFailed
        val blockHeight = if (transaction.isPending) null else transaction.blockHeight.toInt()

        if (isBondAction(transaction, failed)) {
            return listOfNotNull(bondRecord(transaction, failed, blockHeight))
        }

        val userSpends = transaction.incoming.filter { it.address == userAddress }
        val userReceives = transaction.outgoing.filter { it.address == userAddress }
        val spentAssets = userSpends.map { it.asset }.toSet()

        val records = mutableListOf<ThorchainTransactionRecord>()

        userSpends.forEach { transfer ->
            // counterparty must be matched by asset: in a swap the first outgoing
            // entry is the user's own receive of the other asset, not the recipient
            val to = transaction.outgoing.firstOrNull { it.asset == transfer.asset }?.address
            records += ThorchainOutgoingTransactionRecord(
                uid = "${transaction.hash}-${transfer.asset.lowercase()}",
                transactionHash = transaction.hash,
                blockHeight = blockHeight,
                timestamp = transaction.timestamp,
                fee = null,
                failed = failed,
                value = transactionValue(transfer, negative = true),
                to = to,
                sentToSelf = userReceives.any { it.asset == transfer.asset },
                memo = transaction.memo,
                source = source,
                whitelistRequest = to == RunebondConfig.Default.address
                    && RunebondMemo.whitelistRequestNode(transaction.memo, userAddress) != null,
            )
        }

        userReceives.forEach { transfer ->
            // a same-asset receive in an action the user also spent from is change or a
            // self-transfer (or a refund) — already represented by the outgoing record,
            // and a second record would collide with its uid
            if (transfer.asset in spentAssets) return@forEach

            records += ThorchainIncomingTransactionRecord(
                uid = "${transaction.hash}-${transfer.asset.lowercase()}",
                transactionHash = transaction.hash,
                blockHeight = blockHeight,
                timestamp = transaction.timestamp,
                fee = null,
                failed = failed,
                value = transactionValue(transfer),
                from = transaction.incoming.firstOrNull { it.asset == transfer.asset }?.address,
                memo = transaction.memo,
                source = source
            )
        }

        return records
    }

    // A bond is not a transfer to a counterparty, and an unbond does not even name the
    // user on its receiving side: Midgard reports the returned RUNE as leaving for the bond
    // module, with no coins on the user's side. The generic path would show the first as
    // a plain send and drop the second.
    // a failed action comes as type "failed"; the memo still says what it was. A memo is
    // free text on a plain transfer, though: only the action type makes it a bond.
    //
    // Only where nodes are bonded with the native coin. Maya's BOND and UNBOND memos carry an
    // asset and liquidity units in the same places, and read as RUNE bonds they would show
    // the units as an amount of CACAO.
    private fun isBondAction(transaction: Transaction, failed: Boolean): Boolean {
        if (!network.supportsBonding || BondMemo.parse(transaction.memo) == null) return false

        return transaction.type == TYPE_BOND || transaction.type == TYPE_UNBOND || failed
    }

    // null when the action is not this wallet's own
    private fun bondRecord(transaction: Transaction, failed: Boolean, blockHeight: Int?): ThorchainBondTransactionRecord? {
        val memo = BondMemo.parse(transaction.memo) ?: return null
        val direction = when (memo.type) {
            BondMemo.Type.Bond -> ThorchainBondTransactionRecord.Direction.Bond
            BondMemo.Type.Unbond -> ThorchainBondTransactionRecord.Direction.Unbond
        }

        val transfers = when (direction) {
            ThorchainBondTransactionRecord.Direction.Bond -> transaction.incoming.filter { it.address == userAddress }
            // the amount actually returned; the memo only carries what was asked for
            ThorchainBondTransactionRecord.Direction.Unbond -> transaction.outgoing
        }

        // Midgard also lists a bond under the NODE's address. When this wallet is the node
        // (an operator bonding from the node's own address), other providers' bonds to it
        // show up here with none of this wallet's RUNE in them: not its transactions.
        val ownAction = direction != ThorchainBondTransactionRecord.Direction.Bond || transfers.isNotEmpty()
        val amount = transfers.fold(BigInteger.ZERO) { total, transfer -> total + transfer.amount }
            .takeIf { it.signum() > 0 }
            // nothing moved: a failed unbond, shown with the amount it asked for
            ?: memo.amount
            ?: BigInteger.ZERO

        return if (!ownAction) {
            null
        } else {
            ThorchainBondTransactionRecord(
                uid = "${transaction.hash}-bond",
                transactionHash = transaction.hash,
                blockHeight = blockHeight,
                timestamp = transaction.timestamp,
                fee = null,
                failed = failed,
                value = TransactionValue.CoinValue(baseToken, amount.toBigDecimal().movePointLeft(network.decimals)),
                nodeAddress = memo.nodeAddress,
                direction = direction,
                // An operator can unbond a provider it names in the memo. The RUNE then goes
                // to that provider, and none of it is this wallet's.
                recipient = memo.providerAddress.takeIf {
                    direction == ThorchainBondTransactionRecord.Direction.Unbond && it != userAddress
                },
                memo = transaction.memo,
                source = source
            )
        }
    }

    fun token(midgardAsset: String): Token? {
        val denom = denom(midgardAsset) ?: return null

        return if (denom == network.nativeDenom) {
            baseToken
        } else {
            coinManager.getToken(TokenQuery(blockchainType, thorchainAssetType(blockchainType, denom)))
        }
    }

    private fun transactionValue(transfer: CoinTransfer, negative: Boolean = false): TransactionValue {
        val token = token(transfer.asset)
        var amount = transfer.amount.toBigDecimal().movePointLeft(network.decimals)
        if (negative) {
            amount = amount.negate()
        }

        return if (token != null) {
            TransactionValue.CoinValue(token, amount)
        } else {
            val ticker = try {
                network.assetResolver.assetFor(transfer.asset).ticker
            } catch (_: Throwable) {
                transfer.asset.substringAfterLast('.').substringBefore('-').uppercase()
            }
            TransactionValue.TokenValue(
                tokenName = ticker,
                tokenCode = ticker,
                tokenDecimals = network.decimals,
                value = amount
            )
        }
    }

    // Midgard reports swap assets in full notation ("THOR.RUNE") but native token
    // sends in bank-denom notation ("TCY") — assetFor normalizes both; a plain
    // Asset.fromString throws on the delimiter-less denom form and TCY transfers
    // would silently degrade to a coin-less value that every token filter drops
    private fun denom(midgardAsset: String): String? = try {
        network.assetResolver.denomFor(network.assetResolver.assetFor(midgardAsset))
    } catch (_: Throwable) {
        null
    }

    private companion object {
        const val TYPE_BOND = "bond"
        const val TYPE_UNBOND = "unbond"
    }
}
