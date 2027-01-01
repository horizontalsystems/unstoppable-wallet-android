package io.horizontalsystems.walletkit.core.adapters

import io.horizontalsystems.bitcoincore.models.CashToken
import io.horizontalsystems.bitcoincore.models.TransactionInfo
import io.horizontalsystems.bitcoincore.models.TransactionInputInfo
import io.horizontalsystems.bitcoincore.models.TransactionOutputInfo
import io.horizontalsystems.bitcoincore.models.TransactionStatus
import io.horizontalsystems.bitcoincore.models.TransactionType

internal val CATEGORY = "aa".repeat(32)

private fun token(tokens: Long, category: String, nft: CashToken.Nft? = null) =
    if (tokens > 0) CashToken(category, tokens, nft) else null

internal fun input(mine: Boolean = true, tokens: Long = 0, category: String = CATEGORY) =
    TransactionInputInfo(mine, 1000, "input", token(tokens, category))

internal fun output(
    address: String,
    mine: Boolean = false,
    change: Boolean = false,
    tokens: Long = 0,
    category: String = CATEGORY,
    nft: CashToken.Nft? = null,
) = TransactionOutputInfo(mine, change, 1000, address, memo = null, cashToken = token(tokens, category, nft))

internal fun transaction(
    inputs: List<TransactionInputInfo> = listOf(),
    outputs: List<TransactionOutputInfo>,
    amount: Long = 0,
    type: TransactionType = TransactionType.Incoming,
    fee: Long? = null,
    uid: String = "uid",
) = TransactionInfo(
    uid = uid,
    transactionHash = "hash",
    transactionIndex = 0,
    inputs = inputs,
    outputs = outputs,
    amount = amount,
    type = type,
    fee = fee,
    blockHeight = null,
    timestamp = 0,
    status = TransactionStatus.RELAYED,
)
