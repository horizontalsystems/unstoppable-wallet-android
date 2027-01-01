package io.horizontalsystems.walletkit.core.adapters

import io.horizontalsystems.bitcoincore.models.CashToken
import io.horizontalsystems.bitcoincore.models.TransactionInfo
import io.horizontalsystems.bitcoincore.models.TransactionOutputInfo
import io.horizontalsystems.bitcoincore.models.TransactionType

/** What a transaction moved of one CashToken, seen from the wallet. [amount] is in the smallest unit. */
internal data class CashTokenTransfer(val type: TransactionType, val amount: Long, val to: String?)

// Tokens beside an NFT are left out everywhere: the kit neither counts nor spends them
private fun CashToken?.amount(category: String): Long =
    if (this != null && nft == null && this.category == category) amount else 0

/** Categories of the tokens that the wallet received or sent. */
internal val TransactionInfo.cashTokenCategories: List<String>
    get() = (outputs.filter { it.mine }.map { it.cashToken } + inputs.filter { it.mine }.map { it.cashToken })
        .filter { it != null && it.nft == null }
        .mapNotNull { it?.category }
        .distinct()
        .filter { cashTokenTransfer(it) != null }

/** Null when the transaction has nothing to do with the token, or only gives it back as change. */
internal fun TransactionInfo.cashTokenTransfer(category: String): CashTokenTransfer? {
    val spent = inputs.filter { it.mine }.sumOf { it.cashToken.amount(category) }
    val received = outputs.filter { it.mine }.sumOf { it.cashToken.amount(category) }
    if (spent == 0L && received == 0L) return null

    val tokenOutputs = outputs.filter { it.cashToken.amount(category) > 0 }

    return when {
        received > spent -> CashTokenTransfer(TransactionType.Incoming, received - spent, null)
        received < spent -> CashTokenTransfer(TransactionType.Outgoing, spent - received, tokenOutputs.find { !it.mine }?.address)
        else -> {
            val recipients = tokenOutputs.filter { it.mine && !it.changeOutput }
            recipients.firstOrNull()?.let { first ->
                CashTokenTransfer(TransactionType.SentToSelf, recipients.sumOf { it.cashToken.amount(category) }, first.address)
            }
        }
    }
}

/**
 * Whether a transaction with tokens is a payment in coins too. Every output with a token has to hold some satoshis,
 * and these alone are not a payment.
 */
internal val TransactionInfo.movesCoins: Boolean
    get() = amount > countedOutputs.count { it.cashToken != null } * MAX_SATOSHIS_BESIDE_TOKEN

/** The outputs whose satoshis the kit counts in the amount. */
private val TransactionInfo.countedOutputs: List<TransactionOutputInfo>
    get() = when (type) {
        TransactionType.Incoming -> outputs.filter { it.mine }
        TransactionType.Outgoing -> outputs.filter { !it.mine }
        TransactionType.SentToSelf -> outputs.filter { it.mine && !it.changeOutput }
    }

private const val MAX_SATOSHIS_BESIDE_TOKEN = 1000L
