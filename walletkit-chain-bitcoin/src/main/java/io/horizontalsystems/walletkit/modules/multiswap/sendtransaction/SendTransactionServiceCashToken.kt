package io.horizontalsystems.walletkit.modules.multiswap.sendtransaction

import io.horizontalsystems.bitcoincore.transactions.builder.CashTokenTransactionBuilder.BuildError
import io.horizontalsystems.marketkit.models.Token
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.core.App
import io.horizontalsystems.walletkit.core.LocalizedException
import io.horizontalsystems.walletkit.core.adapters.BitcoinBaseAdapter
import io.horizontalsystems.walletkit.core.adapters.CashTokenAdapter
import io.horizontalsystems.walletkit.core.coinCodeWithNetwork
import io.horizontalsystems.walletkit.core.defaultTokenQuery
import io.horizontalsystems.walletkit.core.ethereum.CautionViewItem
import io.horizontalsystems.walletkit.core.factories.FeeRateProviderFactory
import io.horizontalsystems.walletkit.core.providers.Translator
import io.horizontalsystems.walletkit.entities.CoinValue
import io.horizontalsystems.walletkit.modules.send.SendErrorFetchFeeRateFailed
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import java.math.BigDecimal

/** Sends a CashToken. The fee is paid in BCH, so a wallet with tokens and without BCH cannot send. */
class SendTransactionServiceCashToken(
    private val token: Token,
) : AbstractSendTransactionService(false, false) {
    override val sendTransactionSettingsFlow = MutableStateFlow(SendTransactionSettings.Btc())

    private val adapter = App.adapterManager.getAdapterForToken<CashTokenAdapter>(token)
        ?: throw IllegalStateException("No adapter for ${token.coin.code}")

    private val feeToken = App.coinManager.getToken(token.blockchainType.defaultTokenQuery)
        ?: throw IllegalArgumentException("Bitcoin Cash not found for fee calculation")

    private val feeRateProvider = FeeRateProviderFactory.provider(token.blockchainType)!!

    private var sendData: SendTransactionData.CashToken? = null
    private var feeRate: Int? = null
    private var fee: BigDecimal? = null
    private var caution: CautionViewItem? = null

    override fun start(coroutineScope: CoroutineScope) = Unit

    override suspend fun setSendTransactionData(data: SendTransactionData) {
        check(data is SendTransactionData.CashToken)

        var newFeeRate: Int? = null
        var newFee: BigDecimal? = null
        var newCaution: CautionViewItem? = null

        when {
            // The typed amount is not limited to the decimals of the token
            data.amount.stripTrailingZeros().scale() > token.decimals ->
                newCaution = errorCaution(Translator.getString(R.string.NearSend_TooManyDecimals, token.decimals))

            data.amount > adapter.balanceData.available ->
                newCaution = CautionViewItem.fromThrowable(LocalizedException(R.string.Swap_ErrorInsufficientBalance))

            else -> {
                newFeeRate = feeRate()
                if (newFeeRate == null) {
                    newCaution = SendErrorFetchFeeRateFailed.toCautionViewItem()
                } else {
                    withContext(Dispatchers.IO) { runCatching { adapter.fee(data.amount, data.address, newFeeRate) } }
                        .onSuccess { newFee = it }
                        .onFailure { newCaution = feeCaution(it) }
                }
            }
        }

        // Together, so that the state never has new data with an old caution
        sendData = data
        feeRate = newFeeRate
        fee = newFee
        caution = newCaution

        emitState()
    }

    override suspend fun sendTransaction(mevProtectionEnabled: Boolean): SendTransactionResult {
        val data = checkNotNull(sendData) { "Send data not set" }
        val feeRate = checkNotNull(feeRate) { "Fee rate not set" }
        val sortType = BitcoinBaseAdapter.getTransactionSortingType(App.btcBlockchainManager.transactionSortMode(token.blockchainType))

        val record = try {
            withContext(Dispatchers.IO) { adapter.send(data.amount, data.address, feeRate, sortType) }
        } catch (e: BuildError) {
            throw localized(e)
        }

        return SendTransactionResult.Btc(record)
    }

    override fun createState() = SendTransactionServiceState(
        uuid = uuid,
        networkFee = fee?.let { getAmountData(CoinValue(feeToken, it)) },
        cautions = listOfNotNull(caution),
        sendable = fee != null && caution == null,
        loading = sendData == null,
        fields = listOf(),
    )

    private suspend fun feeRate(): Int? = withContext(Dispatchers.IO) {
        try {
            feeRateProvider.getFeeRates().recommended
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    // The errors of the kit have no text
    private fun localized(error: Throwable): Throwable = when (error) {
        is BuildError.AddressWithoutTokenSupport -> LocalizedException(R.string.CashToken_AddressWithoutTokens)
        is BuildError.InsufficientTokens,
        is BuildError.InsufficientCoinsForFee -> LocalizedException(R.string.Swap_ErrorInsufficientBalance)
        else -> error
    }

    private fun feeCaution(error: Throwable) = when (error) {
        is BuildError.InsufficientCoinsForFee -> CautionViewItem.insufficientBalance(feeToken.coinCodeWithNetwork)
        else -> CautionViewItem.fromThrowable(localized(error))
    }

    private fun errorCaution(text: String) = CautionViewItem(Translator.getString(R.string.Error), text, CautionViewItem.Type.Error)
}
