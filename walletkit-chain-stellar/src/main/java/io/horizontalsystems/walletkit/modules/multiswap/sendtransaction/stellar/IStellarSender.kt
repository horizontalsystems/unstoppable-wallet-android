package io.horizontalsystems.walletkit.modules.multiswap.sendtransaction.stellar

import io.horizontalsystems.marketkit.models.Token
import io.horizontalsystems.marketkit.models.TokenType
import io.horizontalsystems.stellarkit.StellarKit
import io.horizontalsystems.stellarkit.room.StellarAsset
import io.horizontalsystems.walletkit.core.managers.StellarKitWrapper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.math.BigDecimal

interface IStellarSender {
    fun getFee(): BigDecimal?

    // Returns the hash Horizon reported for the submitted transaction — the server's
    // StellarTracker verifies DEX swaps on Horizon by it.
    suspend fun sendTransaction(): String
}

class StellarSenderRegular(
    private val address: String,
    private val amount: BigDecimal,
    private val memo: String,
    private val stellarKitWrapper: StellarKitWrapper,
    private val token: Token
) : IStellarSender {
    private val stellarKit = stellarKitWrapper.stellarKit

    override fun getFee() = stellarKit.sendFee

    override suspend fun sendTransaction(): String = withContext(Dispatchers.IO) {
        val memo = memo.ifBlank { null }
        val signer = stellarKitWrapper.signer()

        when (val tokenType = token.tokenQuery.tokenType) {
            is TokenType.Native -> {
                // A payment to an account that is not on the ledger yet is rejected; the
                // first transfer has to create the account instead.
                if (stellarKit.doesAccountExist(address)) {
                    stellarKit.sendNative(address, amount, memo, signer)
                } else {
                    stellarKit.createAccount(address, amount, memo, signer)
                }
            }

            is TokenType.Asset -> {
                val stellarAsset = StellarAsset.Asset(tokenType.code, tokenType.issuer)
                stellarKit.sendAsset(stellarAsset.id, address, amount, memo, signer)
            }

            else -> throw IllegalArgumentException("Unsupported token type $tokenType")
        }
    }
}

class StellarSenderTransactionEnvelope(
    private val transactionEnvelope: String,
    private val stellarKitWrapper: StellarKitWrapper
) : IStellarSender {
    override fun getFee() = StellarKit.estimateFee(transactionEnvelope)

    override suspend fun sendTransaction(): String = withContext(Dispatchers.IO) {
        stellarKitWrapper.stellarKit.sendTransaction(transactionEnvelope, stellarKitWrapper.signer())
    }
}
