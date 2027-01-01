package io.horizontalsystems.walletkit.core.adapters

import io.horizontalsystems.bitcoincore.extensions.toReversedHex
import io.horizontalsystems.bitcoincore.models.BalanceInfo
import io.horizontalsystems.bitcoincore.models.TransactionDataSortType
import io.horizontalsystems.marketkit.models.Token
import io.horizontalsystems.walletkit.core.BalanceData
import io.horizontalsystems.walletkit.core.IAdapter
import io.horizontalsystems.walletkit.core.IBalanceAdapter
import io.horizontalsystems.walletkit.core.IReceiveAdapter
import io.horizontalsystems.walletkit.entities.transactionrecords.bitcoin.BitcoinTransactionRecord
import java.math.BigDecimal

/**
 * A CashToken on top of the Bitcoin Cash adapter of the same account. The history of the token comes from
 * [bitcoinCashAdapter] too, which is the transactions adapter of both.
 */
class CashTokenAdapter(
    private val bitcoinCashAdapter: BitcoinCashAdapter,
    private val token: Token,
    private val category: String,
) : IAdapter, IBalanceAdapter by bitcoinCashAdapter, IReceiveAdapter, IStatusInfoAdapter by bitcoinCashAdapter {

    private val kit = bitcoinCashAdapter.kit

    override fun start() = bitcoinCashAdapter.start()

    override fun stop() = bitcoinCashAdapter.stop()

    override fun refresh() = bitcoinCashAdapter.refresh()

    override val debugInfo: String = ""

    override val balanceData: BalanceData
        get() {
            val balance = kit.tokenBalances[category] ?: BalanceInfo(0, 0, 0)
            return BalanceData(
                available = balance.spendable.toTokens(),
                timeLocked = balance.unspendableTimeLocked.toTokens(),
                notRelayed = balance.unspendableNotRelayed.toTokens(),
            )
        }

    override val receiveAddress: String
        get() = kit.receiveTokenAddress()

    override val isMainNet: Boolean = true

    /** The network fee in BCH. */
    fun fee(amount: BigDecimal, address: String, feeRate: Int): BigDecimal =
        bitcoinCashAdapter.satoshiToBTC(kit.sendTokenFee(address, category, amount.toUnits(), feeRate))

    fun send(amount: BigDecimal, address: String, feeRate: Int, sortType: TransactionDataSortType): BitcoinTransactionRecord? {
        val transaction = kit.sendToken(address, category, amount.toUnits(), feeRate, sortType)

        return kit.getTransaction(transaction.header.hash.toReversedHex())?.let {
            bitcoinCashAdapter.record(it, token)
        }
    }

    private fun Long.toTokens(): BigDecimal = BigDecimal(this).movePointLeft(token.decimals)

    // Exact, because a rounded amount would not be the one that was confirmed
    private fun BigDecimal.toUnits(): Long = movePointRight(token.decimals).longValueExact()
}
