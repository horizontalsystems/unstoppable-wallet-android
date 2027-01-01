package io.horizontalsystems.walletkit.modules.managewallets

import io.horizontalsystems.walletkit.core.Clearable
import io.horizontalsystems.walletkit.core.collectSafely
import io.horizontalsystems.walletkit.core.eligibleTokens
import io.horizontalsystems.walletkit.core.isDefault
import io.horizontalsystems.walletkit.core.isNative
import io.horizontalsystems.walletkit.core.managers.RestoreSettings
import io.horizontalsystems.walletkit.core.managers.WalletManager
import io.horizontalsystems.walletkit.core.restoreSettingTypes
import io.horizontalsystems.walletkit.core.sorting.SortCriterion
import io.horizontalsystems.walletkit.core.sorting.TokenSortContext
import io.horizontalsystems.walletkit.core.sorting.sortedByCriteria
import io.horizontalsystems.walletkit.entities.Account
import io.horizontalsystems.walletkit.entities.AccountType
import io.horizontalsystems.walletkit.entities.Wallet
import io.horizontalsystems.walletkit.modules.balance.BalanceService
import io.horizontalsystems.walletkit.modules.enablecoin.restoresettings.RestoreSettingsService
import io.horizontalsystems.walletkit.modules.receive.FullCoinsProvider
import io.horizontalsystems.marketkit.models.BlockchainType
import io.horizontalsystems.marketkit.models.FullCoin
import io.horizontalsystems.marketkit.models.Token
import io.horizontalsystems.marketkit.models.TokenType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class ManageWalletsService(
    private val walletManager: WalletManager,
    private val restoreSettingsService: RestoreSettingsService,
    private val fullCoinsProvider: FullCoinsProvider?,
    private val account: Account?,
    private val balanceService: BalanceService,
) : Clearable {

    private val _itemsFlow = MutableStateFlow<List<Item>>(listOf())
    val itemsFlow
        get() = _itemsFlow.asStateFlow()

    val accountType: AccountType?
        get() = account?.type

    private var fullCoins = listOf<FullCoin>()
    var items = listOf<Item>()
        private set

    private val coroutineScope = CoroutineScope(Dispatchers.Default)

    private var filter: String = ""

    init {
        coroutineScope.launch {
            walletManager.activeWalletsUpdatedFlow.collectSafely {
                handleUpdated(it)
            }
        }
        coroutineScope.launch {
            restoreSettingsService.approveSettingsFlow.collectSafely {
                enable(it.token, it.settings)
            }
        }

        balanceService.start()

        sync(walletManager.activeWallets)
        syncFullCoins()
        sortItems()
        syncState()
    }

    private fun isEnabled(token: Token): Boolean {
        return walletManager.activeWallets.any { it.token == token }
    }

    private fun sync(walletList: List<Wallet>) {
        fullCoinsProvider?.setActiveWallets(walletList)
    }

    private fun fetchFullCoins(): List<FullCoin> {
        return fullCoinsProvider?.getItems() ?: listOf()
    }

    private fun syncFullCoins() {
        fullCoins = fetchFullCoins()
    }

    private fun sortItems() {
        val allItems = fullCoins.map { getItemsForFullCoin(it) }.flatten()
        val criteria = buildList {
            add(SortCriterion.Enabled)
            if (filter.isNotBlank()) add(SortCriterion.FilterRelevance)
            add(SortCriterion.BalanceTabOrder)
            add(SortCriterion.CodeNativeFirst)
            add(SortCriterion.BlockchainOrder)
            add(SortCriterion.Badge)
        }
        val enabledTokens = allItems.filter { it.enabled }.map { it.token }.toSet()
        val balanceOrder: Map<Token, Int> = balanceService.balanceItemsFlow.value
            .orEmpty()
            .mapIndexed { index, item -> item.wallet.token to index }
            .toMap()
        val sortedTokens = allItems.map { it.token }
            .sortedByCriteria(
                criteria,
                TokenSortContext(
                    enabledTokens = enabledTokens,
                    filter = filter,
                    balanceOrder = balanceOrder,
                )
            )
        val itemsByToken = allItems.associateBy { it.token }
        items = sortedTokens.mapNotNull { itemsByToken[it] }
    }

    private fun getItemsForFullCoin(fullCoin: FullCoin): List<Item> {
        val accountType = account?.type ?: return listOf()
        val eligibleTokens = fullCoin.eligibleTokens(accountType)

        val tokens = if (filter.isNotBlank()) {
            eligibleTokens
        } else if (
            accountType !is AccountType.HdExtendedKey &&
            (eligibleTokens.all { it.type is TokenType.Derived } || eligibleTokens.all { it.type is TokenType.AddressTyped })
        ) {
            eligibleTokens.filter { isEnabled(it) || it.type.isDefault }
        } else {
            eligibleTokens.filter { isEnabled(it) || it.type.isNative }
        }

        return tokens.map { getItemForToken(it) }
    }

    private fun getItemForToken(token: Token): Item {
        val enabled = isEnabled(token)

        return Item(
            token = token,
            enabled = enabled,
            hasInfo = hasInfo(token, enabled)
        )
    }

    private fun hasInfo(token: Token, enabled: Boolean) = when (token.type) {
        is TokenType.Native -> token.blockchainType in listOf(BlockchainType.Zcash, BlockchainType.Monero, BlockchainType.Zano) && enabled
        is TokenType.Derived,
        is TokenType.AddressTyped,
        is TokenType.Eip20,
        is TokenType.Spl,
        is TokenType.Jetton,
        is TokenType.Asset,
        is TokenType.CashToken,
        is TokenType.ZanoAsset -> true
        else -> false
    }

    private fun syncState() {
        _itemsFlow.update {
            buildList { addAll(items) }
        }
    }

    private fun handleUpdated(wallets: List<Wallet>) {
        sync(wallets)
        fullCoins = fetchFullCoins()
        items = items.map { item ->
            val enabled = isEnabled(item.token)
            item.copy(enabled = enabled, hasInfo = hasInfo(item.token, enabled))
        }
        syncState()
    }

    private fun updateSortedItems(token: Token, enable: Boolean) {
        items = items.map { item ->
            if (item.token == token) {
                item.copy(
                    enabled = enable,
                    hasInfo = hasInfo(token, enable)
                )
            } else {
                item
            }
        }
    }

    private fun enable(token: Token, restoreSettings: RestoreSettings) {
        val account = this.account ?: return

        if (restoreSettings.isNotEmpty()) {
            // reload = false: the wallet is saved right below, which creates the
            // adapter with these settings. Triggering a reload here would churn
            // the just-created Monero adapter (two MoneroKit instances racing).
            restoreSettingsService.save(restoreSettings, account, token.blockchainType, reload = false)
        }

        walletManager.save(listOf(Wallet(token, account)))

        updateSortedItems(token, true)
    }

    fun setFilter(filter: String) {
        this.filter = filter
        fullCoinsProvider?.setQuery(filter)

        syncFullCoins()
        sortItems()
        syncState()
    }

    fun enable(token: Token) {
        val account = this.account ?: return

        // A chain's restore settings are chosen with its first wallet; the chain's other
        // tokens run on the same adapter, so they must not ask again or change them.
        val chainEnabled = walletManager.activeWallets.any { it.token.blockchainType == token.blockchainType }

        if (token.blockchainType.restoreSettingTypes.isNotEmpty() && !chainEnabled) {
            restoreSettingsService.approveSettings(token, account)
        } else {
            enable(token, RestoreSettings())
        }
    }

    fun disable(token: Token) {
        walletManager.activeWallets
            .firstOrNull { it.token == token }
            ?.let {
                walletManager.delete(listOf(it))
                updateSortedItems(token, false)
            }
    }

    override fun clear() {
        balanceService.clear()
        coroutineScope.cancel()
    }

    data class Item(
        val token: Token,
        val enabled: Boolean,
        val hasInfo: Boolean
    )
}
