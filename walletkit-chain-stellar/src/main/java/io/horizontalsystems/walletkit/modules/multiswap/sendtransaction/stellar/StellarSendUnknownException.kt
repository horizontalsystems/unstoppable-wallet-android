package io.horizontalsystems.walletkit.modules.multiswap.sendtransaction.stellar

/** The network may have taken the transaction [transactionHash]: sending again could pay twice. */
class StellarSendUnknownException(
    val transactionHash: String,
    cause: Throwable,
) : Exception(cause.message, cause)
