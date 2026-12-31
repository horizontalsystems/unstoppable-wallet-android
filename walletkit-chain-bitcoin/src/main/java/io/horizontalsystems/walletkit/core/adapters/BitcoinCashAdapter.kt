package io.horizontalsystems.walletkit.core.adapters

import io.horizontalsystems.bitcoincash.BitcoinCashKit
import io.horizontalsystems.bitcoincash.BitcoinCashKit.NetworkType
import io.horizontalsystems.bitcoincash.MainNetBitcoinCash
import io.horizontalsystems.bitcoincore.BitcoinCore
import io.horizontalsystems.bitcoincore.models.BalanceInfo
import io.horizontalsystems.bitcoincore.models.BlockInfo
import io.horizontalsystems.bitcoincore.models.TransactionInfo
import io.horizontalsystems.bitcoincore.utils.CashAddressConverter
import io.horizontalsystems.walletkit.core.App
import io.horizontalsystems.walletkit.core.BackgroundManager
import io.horizontalsystems.walletkit.core.ISendBitcoinAdapter
import io.horizontalsystems.walletkit.core.UnsupportedAccountException
import io.horizontalsystems.walletkit.core.UsedAddress
import io.horizontalsystems.walletkit.core.bitcoinCashCoinType
import io.horizontalsystems.walletkit.core.kitCoinType
import io.horizontalsystems.walletkit.entities.AccountType
import io.horizontalsystems.walletkit.entities.Wallet
import io.horizontalsystems.walletkit.entities.transactionrecords.TransactionRecord
import io.horizontalsystems.walletkit.modules.transactions.FilterTransactionType
import io.horizontalsystems.marketkit.models.BlockchainType
import io.horizontalsystems.marketkit.models.Token
import io.horizontalsystems.marketkit.models.TokenQuery
import io.horizontalsystems.marketkit.models.TokenType
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map

class BitcoinCashAdapter(
    override val kit: BitcoinCashKit,
    syncMode: BitcoinCore.SyncMode,
    backgroundManager: BackgroundManager,
    wallet: Wallet,
    /** The token of a category, or null when the user did not add it. */
    internal val addedToken: (category: String) -> Token?,
) : BitcoinBaseAdapter(kit, syncMode, backgroundManager, wallet), BitcoinCashKit.Listener, ISendBitcoinAdapter {

    constructor(
        wallet: Wallet,
        syncMode: BitcoinCore.SyncMode,
        backgroundManager: BackgroundManager,
        addressType: TokenType.AddressType
    ) : this(createKit(wallet, syncMode, addressType), syncMode, backgroundManager, wallet, addedToken(addressType))

    private val transactionsFlow = MutableSharedFlow<List<TransactionInfo>>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    // The wallet of the coin and the wallets of its tokens spend the same outputs, so they share this adapter.
    // It runs from the first start to the last stop.
    private var wallets = 0

    @Volatile
    var stopped = false
        private set

    init {
        kit.listener = this
    }

    @Synchronized
    override fun start() {
        wallets++
        if (wallets == 1) super.start()
    }

    @Synchronized
    override fun stop() {
        wallets--
        if (wallets == 0) {
            stopped = true
            super.stop()
        }
    }

    override suspend fun getTransactions(
        from: TransactionRecord?,
        token: Token?,
        limit: Int,
        transactionType: FilterTransactionType,
        address: String?,
    ): List<TransactionRecord> {
        if (address != null || transactionType == FilterTransactionType.Swap || transactionType == FilterTransactionType.Approve) return listOf()

        val records = mutableListOf<TransactionRecord>()
        val pageSize = maxOf(limit, MIN_PAGE_SIZE)
        var fromUid = from?.uid
        do {
            // The kit filters by the coins, and tokens can move the other way, so the type is checked on the records
            val transactions = kit.transactions(fromUid, null, pageSize)
            transactions.mapNotNullTo(records) { record(it, token)?.takeIf { record -> record.matches(transactionType) } }
            fromUid = transactions.lastOrNull()?.uid
        } while (records.size < limit && transactions.size == pageSize)

        return records.take(limit)
    }

    override fun getTransactionRecordsFlow(
        token: Token?,
        transactionType: FilterTransactionType,
        address: String?,
    ): Flow<List<TransactionRecord>> = when (address) {
        null -> transactionsFlow
            .map { transactions -> transactions.mapNotNull { record(it, token) }.filter { it.matches(transactionType) } }
            .filter { it.isNotEmpty() }
        else -> emptyFlow()
    }

    //
    // BitcoinCashKit Listener
    //

    override val explorerTitle: String
        get() = "blockchair.com"

    override fun getTransactionUrl(transactionHash: String): String =
        "https://blockchair.com/bitcoin-cash/transaction/$transactionHash"

    override fun onBalanceUpdate(balance: BalanceInfo) {
        _balanceUpdatedFlow.tryEmit(Unit)
    }

    override fun onLastBlockInfoUpdate(blockInfo: BlockInfo) {
        _lastBlockUpdatedFlow.tryEmit(Unit)
    }

    override fun onKitStateUpdate(state: BitcoinCore.KitState) {
        setState(state)
    }

    override fun onTransactionsUpdate(inserted: List<TransactionInfo>, updated: List<TransactionInfo>) {
        transactionsFlow.tryEmit(inserted + updated)
    }

    override fun onTransactionsDelete(hashes: List<String>) {
        // ignored for now
    }

    override val blockchainType = BlockchainType.BitcoinCash

    override fun usedAddresses(change: Boolean): List<UsedAddress> =
        kit.usedAddresses(change).map { UsedAddress(it.index, it.address, "https://blockchair.com/bitcoin-cash/address/${it.address}") }

    companion object {
        private const val confirmationsThreshold = 1
        private const val MIN_PAGE_SIZE = 20
        private val addressConverter by lazy { CashAddressConverter(MainNetBitcoinCash().addressSegwitHrp) }

        // The wallets of the tokens follow the default derivation only
        private fun addedToken(addressType: TokenType.AddressType): (String) -> Token? = { category ->
            when (addressType) {
                TokenType.AddressType.Type0 -> null
                TokenType.AddressType.Type145 -> App.coinManager.getToken(TokenQuery(BlockchainType.BitcoinCash, TokenType.CashToken(category)))
            }
        }

        /** The form of an address that says that its owner sees tokens. */
        internal fun tokenAware(address: String): String =
            addressConverter.tokenAware(addressConverter.convert(address)).stringValue

        private fun createKit(
            wallet: Wallet,
            syncMode: BitcoinCore.SyncMode,
            addressType: TokenType.AddressType
        ): BitcoinCashKit {
            val account = wallet.account
            val networkType = getNetworkType(addressType.kitCoinType)
            when (val accountType = account.type) {
                is AccountType.HdExtendedKey -> {
                    return BitcoinCashKit(
                        context = App.instance,
                        extendedKey = accountType.hdExtendedKey,
                        walletId = account.id,
                        syncMode = syncMode,
                        networkType = networkType,
                        confirmationsThreshold = confirmationsThreshold
                    )
                }

                is AccountType.Mnemonic -> {
                    return BitcoinCashKit(
                        context = App.instance,
                        words = accountType.words,
                        passphrase = accountType.passphrase,
                        walletId = account.id,
                        syncMode = syncMode,
                        networkType = networkType,
                        confirmationsThreshold = confirmationsThreshold
                    )
                }

                is AccountType.BitcoinAddress -> {
                    return BitcoinCashKit(
                        context = App.instance,
                        watchAddress = accountType.address,
                        walletId = account.id,
                        syncMode = syncMode,
                        networkType = networkType,
                        confirmationsThreshold = confirmationsThreshold,
                    )
                }

                else -> throw UnsupportedAccountException()
            }

        }

        fun clear(walletId: String) {
            // Both derivations, not just the default: a wallet on the Type0 derivation keeps its
            // own database, and clearing with the default Type145 left it behind entirely.
            MainNetBitcoinCash.CoinType.values().forEach { coinType ->
                BitcoinCashKit.clear(App.instance, getNetworkType(coinType), walletId)
            }
        }

        private fun getNetworkType(kitCoinType: MainNetBitcoinCash.CoinType = MainNetBitcoinCash.CoinType.Type145) =
            NetworkType.MainNet(kitCoinType)

        fun firstAddress(accountType: AccountType, tokenType: TokenType) : String {
            if (tokenType is TokenType.CashToken) {
                return tokenAware(firstAddress(accountType, TokenType.AddressTyped(TokenType.AddressType.Type145)))
            }

            val bitcoinCashCoinType = tokenType.bitcoinCashCoinType ?: throw IllegalArgumentException()

            val kitCoinType = when (bitcoinCashCoinType) {
                TokenType.AddressType.Type0 -> MainNetBitcoinCash.CoinType.Type0
                TokenType.AddressType.Type145 -> MainNetBitcoinCash.CoinType.Type145
            }

            val networkType = NetworkType.MainNet(kitCoinType)

            when (accountType) {
                is AccountType.Mnemonic -> {
                    val seed = accountType.seed

                    val address = BitcoinCashKit.firstAddress(
                        seed,
                        networkType
                    )

                    return address.stringValue
                }
                is AccountType.HdExtendedKey -> {
                    val key = accountType.hdExtendedKey
                    val address = BitcoinCashKit.firstAddress(
                        key,
                        networkType
                    )

                    return address.stringValue
                }
                is AccountType.BitcoinAddress -> {
                    return accountType.address
                }
                else -> throw UnsupportedAccountException()
            }
        }
    }
}
