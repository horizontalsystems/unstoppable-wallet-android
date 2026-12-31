package io.horizontalsystems.walletkit.core.adapters

import com.tonapps.wallet.data.core.entity.SendRequestEntity
import io.horizontalsystems.walletkit.core.IAdapter
import io.horizontalsystems.walletkit.core.IBalanceAdapter
import io.horizontalsystems.walletkit.core.IReceiveAdapter
import io.horizontalsystems.walletkit.core.ISendTonAdapter
import io.horizontalsystems.walletkit.core.managers.TonKitWrapper
import io.horizontalsystems.walletkit.core.managers.statusInfo
import io.horizontalsystems.tonkit.models.Network
import io.horizontalsystems.tonkit.signer.ISigner
import java.math.BigDecimal

abstract class BaseTonAdapter(
    private val tonKitWrapper: TonKitWrapper,
    val decimals: Int
) : IAdapter, IBalanceAdapter, IReceiveAdapter, ISendTonAdapter {

    protected val tonKit = tonKitWrapper.tonKit

    override val debugInfo: String
        get() = ""

    val statusInfo: Map<String, Any>
        get() = tonKit.statusInfo()

    // IReceiveAdapter

    override val receiveAddress: String
        get() = tonKit.receiveAddress.toUserFriendly(false)

    override val isMainNet: Boolean
        get() = tonKit.network == Network.MainNet

    protected fun signer(): ISigner = tonKitWrapper.signer()

    final override suspend fun sign(request: SendRequestEntity) = tonKit.sign(request, signer())

    final override suspend fun send(boc: String) = broadcastTon { tonKit.send(boc) }

    final override suspend fun estimateFee(boc: String): BigDecimal {
        val estimateFee = tonKit.estimateFee(boc)
        return estimateFee.toBigDecimal(9).stripTrailingZeros()
    }
}
