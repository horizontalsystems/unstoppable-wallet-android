package io.horizontalsystems.walletkit.modules.address

import io.horizontalsystems.walletkit.core.App
import io.horizontalsystems.walletkit.core.providers.HsApiKey
import org.web3j.ens.EnsResolver
import org.web3j.protocol.Web3j
import org.web3j.protocol.http.HttpService
import java.net.URI

object EnsResolverHolder {
    val resolver by lazy {
        val okHttpClient = HttpService.getOkHttpClientBuilder().build()
        val appConfig = App.appConfigProvider
        val httpService = HttpService(appConfig.blocksDecodedEthereumRpc, okHttpClient)
        httpService.addHeaders(HsApiKey.headers(URI(appConfig.blocksDecodedEthereumRpc), appConfig.marketApiKey))
        val web3j = Web3j.build(httpService)

        EnsResolver(web3j)
    }
}
