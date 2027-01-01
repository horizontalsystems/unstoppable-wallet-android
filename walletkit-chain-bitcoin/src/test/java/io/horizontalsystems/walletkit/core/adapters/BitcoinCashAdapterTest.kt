package io.horizontalsystems.walletkit.core.adapters

import io.horizontalsystems.bitcoincash.BitcoinCashKit
import io.horizontalsystems.bitcoincore.BitcoinCore
import io.horizontalsystems.bitcoincore.models.BalanceInfo
import io.horizontalsystems.bitcoincore.models.TransactionInfo
import io.horizontalsystems.bitcoincore.models.TransactionType
import io.horizontalsystems.marketkit.models.Blockchain
import io.horizontalsystems.marketkit.models.BlockchainType
import io.horizontalsystems.marketkit.models.Coin
import io.horizontalsystems.marketkit.models.Token
import io.horizontalsystems.marketkit.models.TokenQuery
import io.horizontalsystems.marketkit.models.TokenType
import io.horizontalsystems.walletkit.core.App
import io.horizontalsystems.walletkit.core.BackgroundManager
import io.horizontalsystems.walletkit.core.ICoinManager
import io.horizontalsystems.walletkit.core.managers.TransactionAdapterManager
import io.horizontalsystems.walletkit.core.managers.WalletManager
import io.horizontalsystems.walletkit.entities.Account
import io.horizontalsystems.walletkit.entities.AccountOrigin
import io.horizontalsystems.walletkit.entities.AccountType
import io.horizontalsystems.walletkit.entities.TransactionValue
import io.horizontalsystems.walletkit.entities.Wallet
import io.horizontalsystems.walletkit.entities.transactionrecords.TransactionRecord
import io.horizontalsystems.walletkit.entities.transactionrecords.bitcoin.BitcoinOutgoingTransactionRecord
import io.horizontalsystems.walletkit.modules.transactions.FilterTransactionType
import io.horizontalsystems.walletkit.modules.transactions.TransactionRecordRepository
import io.horizontalsystems.walletkit.modules.transactions.TransactionWallet
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.ArgumentMatchers.any
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import java.math.BigDecimal

class BitcoinCashAdapterTest {

    private val blockchain = Blockchain(BlockchainType.BitcoinCash, "Bitcoin Cash", null)
    private val bch = Token(
        coin = Coin("bitcoin-cash", "Bitcoin Cash", "BCH"),
        blockchain = blockchain,
        type = TokenType.AddressTyped(TokenType.AddressType.Type145),
        decimals = 8,
    )
    private val musd = Token(
        coin = Coin("musd", "Moria USD", "MUSD"),
        blockchain = blockchain,
        type = TokenType.CashToken(CATEGORY),
        decimals = 2,
    )
    private val pusd = Token(
        coin = Coin("pusd", "Paryon USD", "PUSD"),
        blockchain = blockchain,
        type = TokenType.CashToken(OTHER_CATEGORY),
        decimals = 2,
    )
    private val account = Account("id", "Wallet", AccountType.Mnemonic(listOf(), ""), AccountOrigin.Created, 0)

    private val kit = mock(BitcoinCashKit::class.java)
    private val adapter = adapter(addedTokens = listOf(musd))
    private val tokenAdapter = CashTokenAdapter(adapter, musd, CATEGORY)

    @Test
    fun kit_runsFromTheFirstStartToTheLastStop() {
        adapter.start()
        tokenAdapter.start()
        verify(kit, times(1)).start()

        adapter.stop()
        verify(kit, never()).stop()
        assertFalse(adapter.stopped)

        tokenAdapter.stop()
        verify(kit, times(1)).stop()
        assertTrue(adapter.stopped)
    }

    @Test
    fun tokenPayment_isNoPaymentInCoins() {
        history(received(tokens = 120, satoshis = 1000))

        assertEquals(listOf(musd to "1.20"), rows(musd))
        assertEquals(listOf<Any>(), rows(bch))
        assertEquals(listOf(musd to "1.20"), rows(null))
    }

    @Test
    fun paymentInTokensAndCoins_isInBothWallets() {
        history(received(tokens = 120, satoshis = 1001))

        assertEquals(listOf(musd to "1.20"), rows(musd))
        assertEquals(listOf(bch to "0.00001001"), rows(bch))
        assertEquals(listOf(musd to "1.20"), rows(null))
    }

    @Test
    fun tokenThatIsNotAdded_isAPaymentInCoins() {
        history(received(tokens = 120, satoshis = 1000))
        val adapter = adapter(addedTokens = listOf())

        assertEquals(listOf(bch to "0.00001000"), rows(bch, adapter = adapter))
        assertEquals(listOf(bch to "0.00001000"), rows(null, adapter = adapter))
    }

    @Test
    fun history_goesOnAfterAPageWithoutRows() {
        val tokenPayments = List(20) { received(tokens = 1, satoshis = 1000, uid = "token$it") }
        history(*tokenPayments.toTypedArray(), received(satoshis = 5), received(satoshis = 6, uid = "last"))

        assertEquals(listOf(bch to "0.00000005"), rows(bch, limit = 1))
        assertEquals(listOf(bch to "0.00000005", bch to "0.00000006"), rows(bch, limit = 20))
    }

    @Test
    fun filter_followsTheToken() {
        // Coins for tokens: the kit calls it outgoing
        history(
            transaction(
                inputs = listOf(input()),
                outputs = listOf(output("own", mine = true, tokens = 120)),
                amount = 5000,
                type = TransactionType.Outgoing,
            )
        )

        assertEquals(1, rows(musd, FilterTransactionType.Incoming).size)
        assertEquals(0, rows(musd, FilterTransactionType.Outgoing).size)
        assertEquals(0, rows(bch, FilterTransactionType.Incoming).size)
        assertEquals(1, rows(bch, FilterTransactionType.Outgoing).size)

        assertEquals(listOf(musd to "1.20"), rows(null))
        assertEquals(listOf(musd to "1.20"), rows(null, FilterTransactionType.Incoming))
        assertEquals(listOf(bch to "-0.00005000"), rows(null, FilterTransactionType.Outgoing))
    }

    @Test
    fun tradeOfTwoTokens_isOnceUnderEveryFilterOfAllWallets() = runBlocking {
        val trade = transaction(
            inputs = listOf(input(tokens = 120), input(mine = false, tokens = 9, category = OTHER_CATEGORY)),
            outputs = listOf(
                output(ADDRESS, tokens = 120),
                output("own", mine = true, tokens = 9, category = OTHER_CATEGORY),
            ),
        )
        history(trade)
        val adapter = adapter(addedTokens = listOf(musd, pusd))

        assertEquals(listOf(pusd to "0.09"), rows(null, adapter = adapter))
        assertEquals(listOf(pusd to "0.09"), rows(null, FilterTransactionType.Incoming, adapter = adapter))
        assertEquals(listOf(musd to "-1.20"), rows(null, FilterTransactionType.Outgoing, adapter = adapter))

        val updated = async(start = CoroutineStart.UNDISPATCHED) {
            adapter.getTransactionRecordsFlow(null, FilterTransactionType.Outgoing, null).first()
        }
        adapter.onTransactionsUpdate(listOf(trade), listOf())
        assertEquals(listOf(musd to "-1.20"), updated.await().map(::row))
    }

    @Test
    fun changeOfTheSender_doesNotHideReceivedCoins() {
        history(
            transaction(
                outputs = listOf(
                    output("own", mine = true, tokens = 120),
                    output("own", mine = true),
                    output("sender", tokens = 380),
                ),
                amount = 1546,
            )
        )

        assertEquals(listOf(bch to "0.00001546"), rows(bch))
    }

    @Test
    fun tokenOfTheCoinList_isNotAddedWithoutAWallet() {
        App.walletManager = mock(WalletManager::class.java)
        App.coinManager = mock(ICoinManager::class.java)
        `when`(App.coinManager.getToken(TokenQuery(BlockchainType.BitcoinCash, musd.type))).thenReturn(musd)
        val addedToken = BitcoinCashAdapter.addedToken(TokenType.AddressType.Type145)

        `when`(App.walletManager.activeWallets).thenReturn(listOf(Wallet(bch, account), Wallet(pusd, account)))
        assertNull(addedToken(CATEGORY))

        `when`(App.walletManager.activeWallets).thenReturn(listOf(Wallet(bch, account), Wallet(pusd, account), Wallet(musd, account)))
        assertEquals(musd, addedToken(CATEGORY))
        assertNull(BitcoinCashAdapter.addedToken(TokenType.AddressType.Type0)(CATEGORY))
    }

    @Test
    fun shownHistory_followsTheWalletsOfTheTokens() = runBlocking {
        val addedTokens = mutableListOf<Token>()
        val adapter = adapter(addedTokens)
        val source = Wallet(bch, account).transactionSource
        val adapterManager = mock(TransactionAdapterManager::class.java)
        `when`(adapterManager.getAdapter(source)).thenReturn(adapter)
        val repository = TransactionRecordRepository(adapterManager)
        history(received(tokens = 120, satoshis = 1000))

        suspend fun shown(selected: Token?) = withTimeout(10_000) {
            val items = async(start = CoroutineStart.UNDISPATCHED) { repository.itemsFlow.first().map(::row) }
            val wallets = (listOf(bch) + addedTokens).map { TransactionWallet(it, source, null) }
            repository.set(wallets, wallets.find { it.token == selected }, FilterTransactionType.All, null, null)
            items.await()
        }

        for (selected in listOf(null, bch)) {
            addedTokens.clear()
            assertEquals(listOf(bch to "0.00001000"), shown(selected))

            addedTokens.add(musd)
            assertEquals(listOfNotNull((musd to "1.20").takeIf { selected == null }), shown(selected))
        }
        addedTokens.clear()
        assertEquals(listOf(bch to "0.00001000"), shown(bch))
        repository.clear()
    }

    @Test
    fun swapsAndApprovals_areNotReadFromTheKit() = runBlocking<Unit> {
        history(received(satoshis = 5))

        assertEquals(0, rows(bch, FilterTransactionType.Swap).size)
        assertEquals(0, rows(null, FilterTransactionType.Approve).size)
        verify(kit, never()).transactions(any(), any(), any())
    }

    @Test
    fun sentTokens_haveATokenAwareRecipientAndAFeeInCoins() = runBlocking {
        history(
            transaction(
                inputs = listOf(input(tokens = 120)),
                outputs = listOf(output(ADDRESS, tokens = 120)),
                amount = 1300,
                type = TransactionType.Outgoing,
                fee = 300,
            )
        )

        val record = adapter.getTransactions(null, musd, 20, FilterTransactionType.All, null).single() as BitcoinOutgoingTransactionRecord
        assertEquals("bitcoincash:zr6m7j9njldwwzlg9v7v53unlr4jkmx6eycnjehshe", record.to)
        assertEquals(TransactionValue.CoinValue(musd, BigDecimal("-1.20")), record.value)
        assertEquals(TransactionValue.CoinValue(bch, BigDecimal("0.00000300")), record.fee)
    }

    @Test
    fun tokenBalance_hasTheSamePartsAsTheCoinBalance() {
        assertEquals(0, tokenAdapter.balanceData.total.signum())

        `when`(kit.tokenBalances).thenReturn(mapOf("bb".repeat(32) to BalanceInfo(7, 7, 7), CATEGORY to BalanceInfo(20, 1, 99)))

        assertEquals(BigDecimal("0.20"), tokenAdapter.balanceData.available)
        assertEquals(BigDecimal("0.01"), tokenAdapter.balanceData.timeLocked)
        assertEquals(BigDecimal("0.99"), tokenAdapter.balanceData.notRelayed)
    }

    @Test
    fun tokenAmount_isNeverRounded() {
        `when`(kit.sendTokenFee("address", CATEGORY, 120, 2)).thenReturn(300)

        assertEquals(BigDecimal("0.00000300"), tokenAdapter.fee(BigDecimal("1.2"), "address", 2))
        assertThrows(ArithmeticException::class.java) { tokenAdapter.fee(BigDecimal("1.201"), "address", 2) }
        assertThrows(ArithmeticException::class.java) { tokenAdapter.fee(BigDecimal("92233720368547758.08"), "address", 2) }
    }

    private fun adapter(addedTokens: List<Token>): BitcoinCashAdapter {
        val backgroundManager = mock(BackgroundManager::class.java)
        `when`(backgroundManager.stateFlow).thenReturn(MutableSharedFlow())

        return BitcoinCashAdapter(kit, BitcoinCore.SyncMode.Full(), backgroundManager, Wallet(bch, account)) { category ->
            addedTokens.find { it.type == TokenType.CashToken(category) }
        }
    }

    /** Answers in pages like the kit, which starts after the transaction with the given uid. */
    private fun history(vararg transactions: TransactionInfo) = runBlocking<Unit> {
        `when`(kit.transactions(any(), any(), any())).thenAnswer { call ->
            val fromUid = call.getArgument<String?>(0)
            val limit = call.getArgument<Int>(2)
            transactions.drop(transactions.indexOfFirst { it.uid == fromUid } + 1).take(limit)
        }
    }

    private fun received(tokens: Long = 0, satoshis: Long, uid: String = "uid") =
        transaction(outputs = listOf(output("own", mine = true, tokens = tokens)), amount = satoshis, uid = uid)

    private fun rows(
        token: Token?,
        filter: FilterTransactionType = FilterTransactionType.All,
        limit: Int = 20,
        adapter: BitcoinCashAdapter = this.adapter,
    ) = runBlocking {
        adapter.getTransactions(null, token, limit, filter, null).map(::row)
    }

    private fun row(record: TransactionRecord): Pair<Token, String> {
        val value = record.mainValue as TransactionValue.CoinValue
        return value.token to value.value.toPlainString()
    }

    private companion object {
        val OTHER_CATEGORY = "bb".repeat(32)
        const val ADDRESS = "bitcoincash:qr6m7j9njldwwzlg9v7v53unlr4jkmx6eylep8ekg2"
    }
}
