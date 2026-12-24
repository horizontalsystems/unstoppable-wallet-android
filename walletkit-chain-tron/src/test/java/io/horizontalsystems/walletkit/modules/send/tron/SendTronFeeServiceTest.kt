package io.horizontalsystems.walletkit.modules.send.tron

import io.horizontalsystems.marketkit.models.Blockchain
import io.horizontalsystems.marketkit.models.BlockchainType
import io.horizontalsystems.marketkit.models.Coin
import io.horizontalsystems.marketkit.models.Token
import io.horizontalsystems.marketkit.models.TokenType
import io.horizontalsystems.tronkit.models.Contract
import io.horizontalsystems.tronkit.network.CreatedTransaction
import io.horizontalsystems.tronkit.network.RawData
import io.horizontalsystems.tronkit.transaction.Fee
import io.horizontalsystems.walletkit.core.BalanceData
import io.horizontalsystems.walletkit.core.ISendTronAdapter
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.math.BigDecimal
import io.horizontalsystems.tronkit.models.Address as TronAddress

class SendTronFeeServiceTest {

    private val trx = Token(
        Coin("tron", "Tron", "TRX"),
        Blockchain(BlockchainType.Tron, "Tron", null),
        TokenType.Native,
        6,
    )

    private val transaction = CreatedTransaction(
        visible = false,
        txID = "",
        raw_data = RawData(emptyList(), "", "", expiration = 0, timestamp = 0, fee_limit = null),
        raw_data_hex = "",
        Error = null,
    )

    private fun stateFor(fees: List<Fee>): SendTronFeeService.State = runBlocking {
        val service = SendTronFeeService(FeesAdapter(fees), trx)
        service.setCreatedTransaction(transaction)
        service.stateFlow.value
    }

    // The memo fee is charged in TRX on top of the bandwidth, so the user pays it and the
    // balance check must cover it.
    @Test
    fun `the memo fee is part of the fee`() {
        val state = stateFor(listOf(Fee.Bandwidth(points = 336, price = 1000), Fee.Memo(1_000_000)))

        assertEquals(0, BigDecimal("1.336").compareTo(state.fee))
        assertEquals("336 Bandwidth", state.resourcesConsumed)
        assertNull(state.error)
    }

    // The network charges the memo fee outside the fee limit, which only caps the energy.
    @Test
    fun `the memo fee is not part of the fee limit`() {
        val state = stateFor(listOf(Fee.Bandwidth(points = 336, price = 1000), Fee.Memo(1_000_000)))

        assertNull(state.feeLimit)
    }

    private class FeesAdapter(private val fees: List<Fee>) : ISendTronAdapter {
        override val balanceData get() = throw NotImplementedError()
        override val trxBalanceData: BalanceData get() = throw NotImplementedError()
        override suspend fun estimateFee(amount: BigDecimal, to: TronAddress) = fees
        override suspend fun estimateFee(transaction: CreatedTransaction) = fees
        override suspend fun estimateFee(contract: Contract) = fees
        override suspend fun send(amount: BigDecimal, to: TronAddress, feeLimit: Long?): String = throw NotImplementedError()
        override suspend fun send(contract: Contract, feeLimit: Long?): String = throw NotImplementedError()
        override suspend fun send(createdTransaction: CreatedTransaction): String = throw NotImplementedError()
        override suspend fun isAddressActive(address: TronAddress): Boolean = throw NotImplementedError()
        override fun isOwnAddress(address: TronAddress): Boolean = throw NotImplementedError()
    }
}
