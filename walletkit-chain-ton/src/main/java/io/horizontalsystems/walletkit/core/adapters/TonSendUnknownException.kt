package io.horizontalsystems.walletkit.core.adapters

/** The network may have taken the transfer: sending it again could pay twice. */
class TonSendUnknownException(cause: Throwable) : Exception(cause.message, cause)
