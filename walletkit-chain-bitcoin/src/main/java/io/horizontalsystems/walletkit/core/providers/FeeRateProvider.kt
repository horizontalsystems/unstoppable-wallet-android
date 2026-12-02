package io.horizontalsystems.walletkit.core.providers

import io.horizontalsystems.walletkit.core.App
import io.horizontalsystems.walletkit.core.IFeeRateProvider
import io.horizontalsystems.feeratekit.FeeRateKit
import io.horizontalsystems.feeratekit.model.FeeProviderConfig
import io.horizontalsystems.feeratekit.providers.BitcoinFeeProvider
import java.math.BigInteger
import java.net.URI
import kotlin.math.max

class FeeRateProvider(appConfig: IAppConfigProvider) {

    private val feeRateKit: FeeRateKit by lazy {
        FeeRateKit(
            FeeProviderConfig(
                ethEvmUrl = appConfig.blocksDecodedEthereumRpc,
                ethEvmAuth = null,
                ethEvmHeaders = HsApiKey.headers(URI(appConfig.blocksDecodedEthereumRpc), appConfig.marketApiKey),
                bscEvmUrl = FeeProviderConfig.defaultBscEvmUrl(),
                mempoolSpaceUrl = appConfig.mempoolSpaceUrl,
                blockCypherUrl = appConfig.blockCypherUrl,
                torEnabled = App.torKitManager.isTorEnabled
            )
        )
    }

    suspend fun bitcoinFeeRate(): BitcoinFeeProvider.RecommendedFees {
        return feeRateKit.bitcoin()
    }

    suspend fun litecoinFeeRate(): BigInteger {
        return feeRateKit.litecoin()
    }

    suspend fun bitcoinCashFeeRate(): BigInteger {
        return feeRateKit.bitcoinCash()
    }

    suspend fun dashFeeRate(): BigInteger {
        return feeRateKit.dash()
    }

}

class BitcoinFeeRateProvider(private val feeRateProvider: FeeRateProvider) : IFeeRateProvider {
    override val feeRateChangeable = true

    override suspend fun getFeeRates(): FeeRates {
        val bitcoinFeeRate = feeRateProvider.bitcoinFeeRate()
        return FeeRates(
            recommendedRate(bitcoinFeeRate.fastestFee, bitcoinFeeRate.halfHourFee),
            bitcoinFeeRate.minimumFee
        )
    }

    companion object {
        // The half-hour rate is the floor, for an estimator that reports a lower fastest rate.
        fun recommendedRate(fastest: Int, halfHour: Int): Int = max(fastest, halfHour)
    }
}

class LitecoinFeeRateProvider(private val feeRateProvider: FeeRateProvider) : IFeeRateProvider {
    override suspend fun getFeeRates(): FeeRates {
        val feeRate = feeRateProvider.litecoinFeeRate()
        return FeeRates(feeRate.toInt())
    }
}

class BitcoinCashFeeRateProvider(private val feeRateProvider: FeeRateProvider) : IFeeRateProvider {
    override suspend fun getFeeRates(): FeeRates {
        val feeRate = feeRateProvider.bitcoinCashFeeRate()
        return FeeRates(feeRate.toInt())
    }
}

class DashFeeRateProvider(private val feeRateProvider: FeeRateProvider) : IFeeRateProvider {
    override suspend fun getFeeRates(): FeeRates {
        val feeRate = feeRateProvider.dashFeeRate()
        return FeeRates(feeRate.toInt())
    }
}

class ECashFeeRateProvider : IFeeRateProvider {
    override suspend fun getFeeRates(): FeeRates {
        return FeeRates(2)
    }
}
