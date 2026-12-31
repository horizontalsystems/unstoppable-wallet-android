package io.horizontalsystems.walletkit.modules.backuplocal.fullbackup

import android.util.Log
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.annotations.SerializedName
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.core.chain.ChainRegistry
import io.horizontalsystems.walletkit.core.IAccountFactory
import io.horizontalsystems.walletkit.core.IAccountManager
import io.horizontalsystems.walletkit.core.IEnabledWalletStorage
import io.horizontalsystems.walletkit.core.ILocalStorage
import io.horizontalsystems.walletkit.core.managers.BalanceHiddenManager
import io.horizontalsystems.walletkit.core.managers.BaseTokenManager
import io.horizontalsystems.walletkit.core.managers.BtcBlockchainManager
import io.horizontalsystems.walletkit.core.managers.CurrencyManager
import io.horizontalsystems.walletkit.core.managers.EncryptDecryptManager
import io.horizontalsystems.walletkit.core.managers.EvmBlockchainManager
import io.horizontalsystems.walletkit.core.managers.EvmSyncSourceManager
import io.horizontalsystems.walletkit.core.managers.LanguageManager
import io.horizontalsystems.walletkit.core.managers.MarketFavoritesManager
import io.horizontalsystems.walletkit.core.managers.MoneroNodeManager
import io.horizontalsystems.walletkit.core.managers.RestoreSettingType
import io.horizontalsystems.walletkit.core.managers.RestoreSettings
import io.horizontalsystems.walletkit.core.managers.RestoreSettingsManager
import io.horizontalsystems.walletkit.core.managers.WalletManager
import io.horizontalsystems.walletkit.core.managers.ZanoNodeManager
import io.horizontalsystems.walletkit.core.managers.ZcashLightWalletEndpointManager
import io.horizontalsystems.walletkit.core.providers.Translator
import io.horizontalsystems.walletkit.core.stats.StatsManager
import io.horizontalsystems.walletkit.core.storage.BlockchainSettingsStorage
import io.horizontalsystems.walletkit.core.storage.MoneroNodeStorage
import io.horizontalsystems.walletkit.core.storage.ZanoNodeStorage
import io.horizontalsystems.walletkit.core.storage.ZcashEndpointStorage
import io.horizontalsystems.walletkit.entities.Account
import io.horizontalsystems.walletkit.entities.AccountOrigin
import io.horizontalsystems.walletkit.entities.AccountType
import io.horizontalsystems.walletkit.entities.BtcRestoreMode
import io.horizontalsystems.walletkit.entities.EnabledWallet
import io.horizontalsystems.walletkit.entities.LaunchPage
import io.horizontalsystems.walletkit.entities.MoneroNodeRecord
import io.horizontalsystems.walletkit.entities.TransactionDataSortMode
import io.horizontalsystems.walletkit.entities.ZanoNodeRecord
import io.horizontalsystems.walletkit.entities.ZcashEndpointRecord
import io.horizontalsystems.walletkit.modules.backuplocal.BackupLocalModule
import io.horizontalsystems.walletkit.modules.balance.BalanceViewType
import io.horizontalsystems.walletkit.modules.balance.BalanceViewTypeManager
import io.horizontalsystems.walletkit.modules.chart.ChartIndicatorManager
import io.horizontalsystems.walletkit.modules.chart.ChartIndicatorSetting
import io.horizontalsystems.walletkit.modules.chart.ChartIndicatorSettingsDao
import io.horizontalsystems.walletkit.modules.contacts.ContactsRepository
import io.horizontalsystems.walletkit.modules.contacts.model.Contact
import io.horizontalsystems.walletkit.modules.settings.appearance.AppIcon
import io.horizontalsystems.walletkit.modules.settings.appearance.AppIconService
import io.horizontalsystems.walletkit.modules.settings.appearance.LaunchScreenService
import io.horizontalsystems.walletkit.modules.settings.appearance.PriceChangeInterval
import io.horizontalsystems.walletkit.modules.theme.ThemeService
import io.horizontalsystems.walletkit.modules.theme.ThemeType
import io.horizontalsystems.walletkit.toHexString
import io.horizontalsystems.marketkit.models.BlockchainType
import io.horizontalsystems.marketkit.models.TokenQuery
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.security.MessageDigest
import java.util.UUID

@Serializable
enum class BackupSection {
    @SerializedName("contacts")
    Contacts,
    @SerializedName("customRpc")
    CustomRpc,
    @SerializedName("favourites")
    Favourites,
    @SerializedName("preferences")
    Preferences;
}

class BackupFileValidator {
    private val gson: Gson by lazy {
        GsonBuilder()
            .disableHtmlEscaping()
            .enableComplexMapKeySerialization()
            .create()
    }

    fun validate(json: String) {
        val fullBackup = gson.fromJson(json, FullBackup::class.java)
        val walletBackup = gson.fromJson(json, BackupLocalModule.WalletBackup::class.java)

        val isSingleWalletBackup =
            fullBackup.settings == null && walletBackup.crypto != null && walletBackup.type != null && walletBackup.version in 1..2
        val isFullBackup = fullBackup.settings != null && fullBackup.version == 2 && walletBackup.crypto == null && walletBackup.type == null

        if (!isSingleWalletBackup && !isFullBackup) {
            throw Exception("Invalid json format")
        }
    }
}


class BackupProvider(
    private val localStorage: ILocalStorage,
    private val languageManager: LanguageManager,
    private val walletStorage: IEnabledWalletStorage,
    private val settingsManager: RestoreSettingsManager,
    private val accountManager: IAccountManager,
    private val accountFactory: IAccountFactory,
    private val walletManager: WalletManager,
    private val restoreSettingsManager: RestoreSettingsManager,
    private val blockchainSettingsStorage: BlockchainSettingsStorage,
    private val evmBlockchainManager: EvmBlockchainManager,
    private val marketFavoritesManager: MarketFavoritesManager,
    private val balanceViewTypeManager: BalanceViewTypeManager,
    private val appIconService: AppIconService,
    private val themeService: ThemeService,
    private val chartIndicatorManager: ChartIndicatorManager,
    private val chartIndicatorSettingsDao: ChartIndicatorSettingsDao,
    private val balanceHiddenManager: BalanceHiddenManager,
    private val baseTokenManager: BaseTokenManager,
    private val launchScreenService: LaunchScreenService,
    private val currencyManager: CurrencyManager,
    private val btcBlockchainManager: BtcBlockchainManager,
    private val evmSyncSourceManager: EvmSyncSourceManager,
    private val moneroNodeManager: MoneroNodeManager,
    private val moneroNodeStorage: MoneroNodeStorage,
    private val zanoNodeManager: ZanoNodeManager,
    private val zanoNodeStorage: ZanoNodeStorage,
    private val zcashEndpointManager: ZcashLightWalletEndpointManager,
    private val zcashEndpointStorage: ZcashEndpointStorage,
    private val contactsRepository: ContactsRepository,
    private val statsManager: StatsManager
) {
    private val encryptDecryptManager by lazy { EncryptDecryptManager() }
    private val version = 2

    private val gson: Gson by lazy {
        GsonBuilder()
            .disableHtmlEscaping()
            .enableComplexMapKeySerialization()
            .create()
    }

    private fun decrypted(crypto: BackupLocalModule.BackupCrypto, passphrase: String): ByteArray {
        val kdfParams = crypto.kdfparams
        val key = EncryptDecryptManager.getKey(passphrase, kdfParams) ?: throw RestoreException.EncryptionKeyException

        if (EncryptDecryptManager.passwordIsCorrect(crypto.mac, crypto.ciphertext, key)) {
            return encryptDecryptManager.decrypt(crypto.ciphertext, key, crypto.cipherparams.iv)
        } else {
            throw RestoreException.InvalidPasswordException
        }
    }

    @Throws
    fun accountType(backup: BackupLocalModule.WalletBackup, passphrase: String): AccountType {
        val decrypted = decrypted(backup.crypto, passphrase)
        return BackupLocalModule.getAccountTypeFromData(backup.type, decrypted)
    }

    fun restoreSingleWalletBackup(
        type: AccountType,
        accountName: String,
        backup: BackupLocalModule.WalletBackup
    ) {
        val account = accountFactory.account(accountName, type, AccountOrigin.Restored, backup.manualBackup, true)
        accountManager.save(account)

        val enabledWalletBackups = backup.enabledWallets ?: listOf()
        val enabledWallets = enabledWalletBackups.map {
            EnabledWallet(
                tokenQueryId = it.tokenQueryId,
                accountId = account.id,
                coinName = it.coinName,
                coinCode = it.coinCode,
                coinDecimals = it.decimals,
                coinImage = null
            )
        }
        walletManager.saveEnabledWallets(enabledWallets)

        enabledWalletBackups.forEach { enabledWalletBackup ->
            TokenQuery.fromId(enabledWalletBackup.tokenQueryId)?.let { tokenQuery ->
                if (!enabledWalletBackup.settings.isNullOrEmpty()) {
                    val restoreSettings = RestoreSettings()
                    // Gson reads a setting type this version does not know as a null key
                    enabledWalletBackup.settings.forEach { (restoreSettingType: RestoreSettingType?, value) ->
                        restoreSettings[restoreSettingType ?: return@forEach] = value
                    }
                    restoreSettingsManager.save(restoreSettings, account, tokenQuery.blockchainType)
                }
            }
        }
    }

    private fun restoreWallets(walletBackupItems: List<WalletBackupItem>) {
        val accounts = mutableListOf<Account>()
        val enabledWallets = mutableListOf<EnabledWallet>()

        walletBackupItems.forEach {
            val account = it.account
            val wallets = it.enabledWallets.map {
                EnabledWallet(
                    tokenQueryId = it.tokenQueryId,
                    accountId = account.id,
                    coinName = it.coinName,
                    coinCode = it.coinCode,
                    coinDecimals = it.decimals,
                    coinImage = null
                )
            }

            accounts.add(account)
            enabledWallets.addAll(wallets)

            it.enabledWallets.forEach { enabledWalletBackup ->
                TokenQuery.fromId(enabledWalletBackup.tokenQueryId)?.let { tokenQuery ->
                    if (!enabledWalletBackup.settings.isNullOrEmpty()) {
                        val restoreSettings = RestoreSettings()
                        enabledWalletBackup.settings.forEach { (restoreSettingType: RestoreSettingType?, value) ->
                            restoreSettings[restoreSettingType ?: return@forEach] = value
                        }
                        restoreSettingsManager.save(restoreSettings, account, tokenQuery.blockchainType)
                    }
                }
            }
        }

        if (accounts.isNotEmpty()) {
            accountManager.import(accounts)
            walletManager.saveEnabledWallets(enabledWallets)
        }
    }

    /**
     * Restores preference and custom-RPC settings from a full backup.
     * [Settings.uiStatsEnabled] is applied via [StatsManager], using `false`
     * when the field is missing (legacy backups).
     */
    private suspend fun restoreSettings(
        settings: Settings,
        passphrase: String,
        sections: Set<BackupSection> = BackupSection.entries.toSet()
    ) {
        if (BackupSection.Preferences in sections) {
            balanceViewTypeManager.setViewType(settings.balanceViewType)

            withContext(Dispatchers.Main) {
                try {
                    themeService.setThemeType(settings.currentTheme)
                    languageManager.currentLocaleTag = settings.language
                } catch (e: Exception) {
                    Log.e("e", "theme type restore", e)
                }
            }

            restoreChartSettings(settings.chartIndicatorsEnabled, settings.chartIndicators)

            balanceHiddenManager.setBalanceAutoHidden(settings.balanceAutoHidden)

            settings.conversionTokenQueryId?.let { baseTokenManager.setBaseTokenQueryId(it) }

            launchScreenService.setLaunchScreen(settings.launchScreen)
            localStorage.marketsTabEnabled = settings.marketsTabEnabled
            localStorage.balanceTabButtonsEnabled = settings.balanceHideButtons ?: false
            localStorage.priceChangeInterval = settings.priceChangeMode ?: PriceChangeInterval.LAST_24H
            currencyManager.setBaseCurrencyCode(settings.baseCurrency)

            settings.btcModes.forEach { btcMode ->
                val blockchainType = BlockchainType.fromUid(btcMode.blockchainTypeId)

                val restoreMode = BtcRestoreMode.values().firstOrNull { it.raw == btcMode.restoreMode }
                restoreMode?.let { btcBlockchainManager.save(it, blockchainType) }

                val sortMode = TransactionDataSortMode.values().firstOrNull { it.raw == btcMode.sortMode }
                sortMode?.let { btcBlockchainManager.save(sortMode, blockchainType) }
            }

            settings.solanaSyncSource?.let {
                blockchainSettingsStorage.save(settings.solanaSyncSource.name, BlockchainType.Solana)
            }

            settings.thorchainSyncSource?.let {
                blockchainSettingsStorage.save(settings.thorchainSyncSource.name, BlockchainType.Thorchain)
            }

            if (settings.appIcon != (localStorage.appIcon ?: AppIcon.Main).titleText) {
                AppIcon.fromTitle(settings.appIcon)?.let { appIconService.setAppIcon(it) }
            }

            statsManager.toggleUiStats(settings.uiStatsEnabled ?: false)
        }

        if (BackupSection.CustomRpc in sections) {
            settings.evmSyncSources.custom.forEach { syncSource ->
                val blockchainType = BlockchainType.fromUid(syncSource.blockchainTypeId)
                val auth = syncSource.auth?.let {
                    val decryptedAuth = decrypted(it, passphrase)
                    String(decryptedAuth, Charsets.UTF_8)
                }
                evmSyncSourceManager.saveSyncSource(blockchainType, syncSource.url, auth)
            }

            settings.evmSyncSources.selected.forEach { syncSource ->
                val blockchainType = BlockchainType.fromUid(syncSource.blockchainTypeId)
                blockchainSettingsStorage.save(syncSource.url, blockchainType)

                // Restoring custom RPCs above turned Auto-Select off for their chains. A backup
                // that carries the setting restores it; an older one lets the default be derived
                // again from the restored selection.
                val autoSelect = syncSource.autoSelect
                if (autoSelect != null) {
                    blockchainSettingsStorage.saveEvmAutoSelect(autoSelect, blockchainType)
                } else {
                    blockchainSettingsStorage.deleteEvmAutoSelect(blockchainType)
                }
                // A kit that is running was built with the source and the fallback list from
                // before the restore: it is rebuilt with the restored ones
                evmSyncSourceManager.selectionChanged(blockchainType)
            }

            settings.moneroNodes?.custom?.forEach { node ->
                val password = node.password?.let {
                    val decryptedPassword = decrypted(it, passphrase)
                    String(decryptedPassword, Charsets.UTF_8)
                }
                moneroNodeStorage.save(MoneroNodeRecord(node.url, node.login, password, node.trusted))
            }

            settings.moneroNodes?.selected?.forEach { node ->
                blockchainSettingsStorage.saveMoneroNode(node.url)
            }

            settings.moneroNodes?.autoSelect?.let {
                blockchainSettingsStorage.saveMoneroAutoSelect(it)
            }

            settings.zanoNodes?.custom?.forEach { node ->
                zanoNodeStorage.save(ZanoNodeRecord(node.url))
            }

            settings.zanoNodes?.selected?.forEach { node ->
                blockchainSettingsStorage.saveZanoNode(node.url)
            }

            settings.zanoNodes?.let { zanoNodes ->
                // A backup that carries the setting restores it; an older one lets the default
                // be derived again from the restored selection.
                val autoSelect = zanoNodes.autoSelect
                if (autoSelect != null) {
                    blockchainSettingsStorage.saveZanoAutoSelect(autoSelect)
                } else {
                    blockchainSettingsStorage.deleteZanoAutoSelect()
                }
                // A kit that is running syncs from the node of before the restore: it is
                // started again on the restored one
                zanoNodeManager.retryCurrentNode()
            }

            settings.zcashEndpoints?.custom?.forEach { endpoint ->
                zcashEndpointStorage.save(ZcashEndpointRecord(endpoint.url))
            }

            settings.zcashEndpoints?.selected?.forEach { endpoint ->
                blockchainSettingsStorage.saveZcashEndpoint(endpoint.url)
            }

            settings.zcashEndpoints?.autoSelect?.let {
                blockchainSettingsStorage.saveZcashAutoSelect(it)
            }
        }
    }

    private fun restoreChartSettings(
        chartIndicatorsEnabled: Boolean,
        chartIndicators: ChartIndicators
    ) {
        if (chartIndicatorsEnabled) {
            chartIndicatorManager.enable()
        } else {
            chartIndicatorManager.disable()
        }

        val defaultChartSettings = ChartIndicatorSettingsDao.defaultData()

        val rsi = chartIndicators.rsi
        val rsiDefaults = defaultChartSettings.filter { it.type == ChartIndicatorSetting.IndicatorType.RSI }
        val rsiChartSettings = rsiDefaults.sortedBy { it.index }.take(rsi.size).map { default ->
            val imported = rsi[default.index - 1]
            default.copy(
                extraData = mapOf(
                    "period" to imported.period.toString()
                ),
                enabled = imported.enabled
            )
        }

        val ma = chartIndicators.ma
        val maDefaults = defaultChartSettings.filter { it.type == ChartIndicatorSetting.IndicatorType.MA }
        val maChartSettings = maDefaults.sortedBy { it.index }.take(ma.size).map { default ->
            val imported = ma[default.index - 1]
            default.copy(
                extraData = mapOf(
                    "period" to imported.period.toString(),
                    "maType" to imported.type.uppercase(),
                ),
                enabled = imported.enabled
            )
        }

        val macd = chartIndicators.macd
        val macdDefaults = defaultChartSettings.filter { it.type == ChartIndicatorSetting.IndicatorType.MACD }
        val macdChartSettings = macdDefaults.sortedBy { it.index }.take(macd.size).map { default ->
            val imported = macd[default.index - 1]
            default.copy(
                extraData = mapOf(
                    "fast" to imported.fast.toString(),
                    "slow" to imported.slow.toString(),
                    "signal" to imported.signal.toString(),
                ),
                enabled = imported.enabled
            )
        }

        chartIndicatorSettingsDao.insertAll(rsiChartSettings + maChartSettings + macdChartSettings)
    }

    @Throws
    suspend fun restoreFullBackup(fullBackup: DecryptedFullBackup, passphrase: String) {
        val sections = fullBackup.sections

        if (fullBackup.wallets.isNotEmpty()) {
            restoreWallets(fullBackup.wallets)
        }

        if (BackupSection.Favourites in sections && fullBackup.watchlist.isNotEmpty()) {
            marketFavoritesManager.addAll(fullBackup.watchlist)
        }

        if (BackupSection.Preferences in sections || BackupSection.CustomRpc in sections) {
            restoreSettings(fullBackup.settings, passphrase, sections)
        }

        if (BackupSection.Contacts in sections && fullBackup.contacts.isNotEmpty()) {
            contactsRepository.restore(fullBackup.contacts)
        }
    }

    fun decryptedFullBackup(fullBackup: FullBackup, passphrase: String): DecryptedFullBackup {
        val sections = fullBackup.sections?.toSet() ?: BackupSection.entries.toSet()

        val walletBackupItems = mutableListOf<WalletBackupItem>()

        fullBackup.wallets?.forEach { walletBackup2 ->
            val backup = walletBackup2.backup
            val type = accountType(backup, passphrase)
            val name = walletBackup2.name

            val account = if (type.isWatchAccountType) {
                accountFactory.watchAccount(name, type)
            } else {
                accountFactory.account(name, type, AccountOrigin.Restored, backup.manualBackup, backup.fileBackup)
            }

            walletBackupItems.add(
                WalletBackupItem(
                    account = account,
                    enabledWallets = backup.enabledWallets ?: listOf()
                )
            )
        }

        var contacts = listOf<Contact>()
        if (BackupSection.Contacts in sections) {
            fullBackup.contacts?.let {
                val decrypted = decrypted(it, passphrase)
                val contactsBackupJson = String(decrypted, Charsets.UTF_8)
                contacts = contactsRepository.parseFromJson(contactsBackupJson)
            }
        }

        val watchlist = if (BackupSection.Favourites in sections) fullBackup.watchlist ?: listOf() else listOf()

        return DecryptedFullBackup(
            wallets = walletBackupItems,
            watchlist = watchlist,
            settings = fullBackup.settings,
            contacts = contacts,
            sections = sections
        )
    }

    private fun fullBackupItems(
        accounts: List<Account>,
        watchlist: List<String>,
        contacts: List<Contact>,
        customRpcsCount: Int?
    ): BackupItems {
        val nonWatchAccounts = accounts.filter { !it.isWatchAccount }.sortedBy { it.name.lowercase() }
        val watchAccounts = accounts.filter { it.isWatchAccount }.sortedBy { it.name.lowercase() }
        return BackupItems(
            accounts = nonWatchAccounts + watchAccounts,
            watchlist = watchlist.ifEmpty { null }?.size,
            contacts = contacts.ifEmpty { null }?.size,
            customRpc = customRpcsCount,
        )
    }

    fun fullBackupItems(): BackupItems {
        val evmAndTronCustomRpcsCount = evmBlockchainManager.allBlockchains.sumOf {
            evmSyncSourceManager.customSyncSources(it.type).size
        } + evmSyncSourceManager.customSyncSources(BlockchainType.Tron).size
        val customRpcsTotal = evmAndTronCustomRpcsCount +
            moneroNodeManager.customNodes.size +
            zanoNodeManager.customNodes.size +
            zcashEndpointManager.customEndpoints.size
        return fullBackupItems(
            accounts = accountManager.accounts,
            watchlist = marketFavoritesManager.getAll().map { it.coinUid },
            contacts = contactsRepository.contacts,
            customRpcsCount = customRpcsTotal.takeIf { it > 0 }
        )
    }

    fun fullBackupItems(decryptedFullBackup: DecryptedFullBackup): BackupItems {
        val customRpcsCount = if (BackupSection.CustomRpc in decryptedFullBackup.sections) {
            val evmCount = decryptedFullBackup.settings.evmSyncSources.custom.size
            val moneroCount = decryptedFullBackup.settings.moneroNodes?.custom?.size ?: 0
            val zanoCount = decryptedFullBackup.settings.zanoNodes?.custom?.size ?: 0
            val zcashCount = decryptedFullBackup.settings.zcashEndpoints?.custom?.size ?: 0
            (evmCount + moneroCount + zanoCount + zcashCount).takeIf { it > 0 }
        } else {
            null
        }
        return fullBackupItems(
            accounts = decryptedFullBackup.wallets.map { it.account },
            watchlist = decryptedFullBackup.watchlist,
            contacts = decryptedFullBackup.contacts,
            customRpcsCount = customRpcsCount
        ).copy(sections = decryptedFullBackup.sections)
    }

    fun shouldShowReplaceWarning(decryptedFullBackup: DecryptedFullBackup?): Boolean {
        return decryptedFullBackup != null && decryptedFullBackup.contacts.isNotEmpty() && contactsRepository.contacts.isNotEmpty()
    }

    @Throws
    fun createWalletBackup(account: Account, passphrase: String): String {
        val backup = walletBackup(account, passphrase)
        return gson.toJson(backup)
    }

    /**
     * Builds an encrypted full-backup JSON for the given accounts and sections.
     * Preference backups include [Settings.uiStatsEnabled] (Share UI data),
     * writing the effective default (`false`) when the preference is unset.
     */
    @Throws
    fun createFullBackup(accountIds: List<String>, passphrase: String, sections: Set<BackupSection> = BackupSection.entries.toSet()): String {
        val wallets = accountManager.accounts
            .filter { accountIds.contains(it.id) }
            .map {
                val accountBackup = walletBackup(it, passphrase)
                WalletBackup2(it.name, accountBackup)
            }

        val watchlist = if (BackupSection.Favourites in sections)
            marketFavoritesManager.getAll().map { it.coinUid }
        else
            listOf()

        val btcModes = btcBlockchainManager.allBlockchains.map { blockchain ->
            val restoreMode = btcBlockchainManager.restoreMode(blockchain.type)
            val sortMode = btcBlockchainManager.transactionSortMode(blockchain.type)
            BtcMode(blockchain.uid, restoreMode.raw, sortMode.raw)
        }

        val selectedEvmSyncSources = evmBlockchainManager.allBlockchains.map { blockchain ->
            val syncSource = evmSyncSourceManager.getSyncSource(blockchain.type)
            val autoSelect = evmSyncSourceManager.autoSelect.isEnabled(blockchain.type)
                .takeIf { evmSyncSourceManager.autoSelect.isSupported(blockchain.type) }
            EvmSyncSourceBackup(blockchain.uid, syncSource.uri.toString(), null, autoSelect)
        }

        val customEvmSyncSources = if (BackupSection.CustomRpc in sections) {
            evmBlockchainManager.allBlockchains.map { blockchain ->
                val customEvmSyncSources = evmSyncSourceManager.customSyncSources(blockchain.type)
                customEvmSyncSources.map { syncSource ->
                    val auth = syncSource.auth?.let { encrypted(it, passphrase) }
                    EvmSyncSourceBackup(blockchain.uid, syncSource.uri.toString(), auth)
                }
            }.flatten()
        } else {
            listOf()
        }

        val tronSyncSource = evmSyncSourceManager.getSyncSource(BlockchainType.Tron)
        val selectedTronSyncSource = EvmSyncSourceBackup(BlockchainType.Tron.uid, tronSyncSource.uri.toString(), null)
        val customTronSyncSources = if (BackupSection.CustomRpc in sections) {
            evmSyncSourceManager.customSyncSources(BlockchainType.Tron).map { syncSource ->
                val auth = syncSource.auth?.let { encrypted(it, passphrase) }
                EvmSyncSourceBackup(BlockchainType.Tron.uid, syncSource.uri.toString(), auth)
            }
        } else {
            listOf()
        }

        val evmSyncSources = EvmSyncSources(
            selected = selectedEvmSyncSources + selectedTronSyncSource,
            custom = customEvmSyncSources + customTronSyncSources
        )

        val solanaSyncSource = ChainRegistry[BlockchainType.Solana]?.backupSyncSourceName()
            ?.let { SolanaSyncSource(BlockchainType.Solana.uid, it) }

        val thorchainSyncSource = ChainRegistry[BlockchainType.Thorchain]?.backupSyncSourceName()
            ?.let { ThorchainSyncSource(BlockchainType.Thorchain.uid, it) }

        val selectedMoneroNode = MoneroNodeBackup(BlockchainType.Monero.uid, moneroNodeManager.currentNode.host, null, null, false)
        val customMoneroNodes = if (BackupSection.CustomRpc in sections) {
            moneroNodeManager.customNodes.map { node ->
                val password = node.password?.let { encrypted(it, passphrase) }
                MoneroNodeBackup(BlockchainType.Monero.uid, node.host, node.username, password, node.trusted)
            }
        } else {
            listOf()
        }
        val moneroNodes = MoneroNodes(listOf(selectedMoneroNode), customMoneroNodes, moneroNodeManager.autoSelectEnabled)

        val selectedZanoNode = ZanoNodeBackup(BlockchainType.Zano.uid, zanoNodeManager.currentNode.host)
        val customZanoNodes = if (BackupSection.CustomRpc in sections) {
            zanoNodeManager.customNodes.map { ZanoNodeBackup(BlockchainType.Zano.uid, it.host) }
        } else {
            listOf()
        }
        val zanoNodes = ZanoNodes(listOf(selectedZanoNode), customZanoNodes, zanoNodeManager.autoSelectEnabled)

        val selectedZcashEndpoint = ZcashEndpointBackup(BlockchainType.Zcash.uid, zcashEndpointManager.currentEndpoint.url)
        val customZcashEndpoints = if (BackupSection.CustomRpc in sections) {
            zcashEndpointManager.customEndpoints.map { ZcashEndpointBackup(BlockchainType.Zcash.uid, it.url) }
        } else {
            listOf()
        }
        val zcashEndpoints = ZcashEndpoints(listOf(selectedZcashEndpoint), customZcashEndpoints, zcashEndpointManager.autoSelectEnabled)

        val chartIndicators = chartIndicators()

        val settings = Settings(
            balanceViewType = balanceViewTypeManager.balanceViewTypeFlow.value,
            appIcon = localStorage.appIcon?.titleText ?: AppIcon.Main.titleText,
            currentTheme = themeService.selectedTheme,
            chartIndicatorsEnabled = localStorage.chartIndicatorsEnabled,
            chartIndicators = chartIndicators,
            balanceAutoHidden = balanceHiddenManager.balanceAutoHidden,
            conversionTokenQueryId = baseTokenManager.token?.tokenQuery?.id,
            language = languageManager.currentLocaleTag,
            launchScreen = launchScreenService.selectedLaunchScreen,
            marketsTabEnabled = localStorage.marketsTabEnabled,
            balanceHideButtons = localStorage.balanceTabButtonsEnabled,
            baseCurrency = currencyManager.baseCurrency.code,
            btcModes = btcModes,
            priceChangeMode = localStorage.priceChangeInterval,
            evmSyncSources = evmSyncSources,
            solanaSyncSource = solanaSyncSource,
            thorchainSyncSource = thorchainSyncSource,
            moneroNodes = moneroNodes,
            zanoNodes = zanoNodes,
            zcashEndpoints = zcashEndpoints,
            uiStatsEnabled = localStorage.uiStatsEnabled ?: false,
        )

        val contacts = if (BackupSection.Contacts in sections && contactsRepository.contacts.isNotEmpty())
            encrypted(contactsRepository.asJsonString, passphrase)
        else
            null

        val fullBackup = FullBackup(
            wallets = wallets.ifEmpty { null },
            watchlist = watchlist.ifEmpty { null },
            settings = settings,
            contacts = contacts,
            sections = sections.toList(),
            timestamp = System.currentTimeMillis() / 1000,
            version = version,
            id = UUID.randomUUID().toString()
        )

        return gson.toJson(fullBackup)
    }

    private fun chartIndicators(): ChartIndicators {
        val indicators = chartIndicatorSettingsDao.getAllBlocking()
        val rsi = indicators
            .filter { it.type == ChartIndicatorSetting.IndicatorType.RSI }
            .map { chartIndicatorSetting ->
                val data = chartIndicatorSetting.getTypedDataRsi()
                RsiBackup(
                    period = data.period,
                    enabled = chartIndicatorSetting.enabled
                )
            }
        val ma = indicators
            .filter { it.type == ChartIndicatorSetting.IndicatorType.MA }
            .map { chartIndicatorSetting ->
                val data = chartIndicatorSetting.getTypedDataMA()
                MaBackup(
                    type = data.maType.lowercase(),
                    period = data.period,
                    enabled = chartIndicatorSetting.enabled
                )
            }
        val macd = indicators
            .filter { it.type == ChartIndicatorSetting.IndicatorType.MACD }
            .map { chartIndicatorSetting ->
                val data = chartIndicatorSetting.getTypedDataMacd()
                MacdBackup(
                    fast = data.fast,
                    slow = data.slow,
                    signal = data.signal,
                    enabled = chartIndicatorSetting.enabled
                )
            }
        return ChartIndicators(rsi, ma, macd)
    }

    private fun getId(value: ByteArray): String {
        val md = MessageDigest.getInstance("SHA-512")
        val digest = md.digest(value)
        return digest.toHexString()
    }

    private fun encrypted(data: String, passphrase: String): BackupLocalModule.BackupCrypto {
        val kdfParams = BackupLocalModule.kdfParams()
        val secretText = data.toByteArray(Charsets.UTF_8)
        val key = EncryptDecryptManager.getKey(passphrase, kdfParams) ?: throw Exception("Couldn't get encryption key")

        val iv = EncryptDecryptManager.generateRandomBytes(16).toHexString()
        val encrypted = encryptDecryptManager.encrypt(secretText, key, iv)
        val mac = EncryptDecryptManager.generateMac(key, encrypted.toByteArray())

        return BackupLocalModule.BackupCrypto(
            cipher = "aes-128-ctr",
            cipherparams = BackupLocalModule.CipherParams(iv),
            ciphertext = encrypted,
            kdf = "scrypt",
            kdfparams = kdfParams,
            mac = mac.toHexString()
        )
    }

    @Throws
    private fun walletBackup(account: Account, passphrase: String): BackupLocalModule.WalletBackup {
        val kdfParams = BackupLocalModule.kdfParams()
        val secretText = BackupLocalModule.getDataForEncryption(account.type)
        val id = getId(secretText)
        val key = EncryptDecryptManager.getKey(passphrase, kdfParams) ?: throw Exception("Couldn't get encryption key")

        val iv = EncryptDecryptManager.generateRandomBytes(16).toHexString()
        val encrypted = encryptDecryptManager.encrypt(secretText, key, iv)
        val mac = EncryptDecryptManager.generateMac(key, encrypted.toByteArray())

        val wallets = walletStorage.enabledWallets(account.id)

        val enabledWalletsBackup = wallets.mapNotNull {
            val tokenQuery = TokenQuery.fromId(it.tokenQueryId) ?: return@mapNotNull null
            val settings = settingsManager.settings(account, tokenQuery.blockchainType).values
            BackupLocalModule.EnabledWalletBackup(
                tokenQueryId = it.tokenQueryId,
                coinName = it.coinName,
                coinCode = it.coinCode,
                decimals = it.coinDecimals,
                settings = settings.ifEmpty { null }
            )
        }

        val crypto = BackupLocalModule.BackupCrypto(
            cipher = "aes-128-ctr",
            cipherparams = BackupLocalModule.CipherParams(iv),
            ciphertext = encrypted,
            kdf = "scrypt",
            kdfparams = kdfParams,
            mac = mac.toHexString()
        )

        return BackupLocalModule.WalletBackup(
            crypto = crypto,
            id = id,
            type = BackupLocalModule.getAccountTypeString(account.type),
            enabledWallets = enabledWalletsBackup,
            manualBackup = account.isBackedUp,
            fileBackup = account.isFileBackedUp,
            timestamp = System.currentTimeMillis() / 1000,
            version = version
        )
    }

}

data class WalletBackupItem(
    val account: Account,
    val enabledWallets: List<BackupLocalModule.EnabledWalletBackup>
)

data class DecryptedFullBackup(
    val wallets: List<WalletBackupItem>,
    val watchlist: List<String>,
    val settings: Settings,
    val contacts: List<Contact>,
    val sections: Set<BackupSection> = BackupSection.entries.toSet()
)

data class BackupItem(
    val title: String,
    val subtitle: String
)

data class BackupItems(
    val accounts: List<Account>,
    val watchlist: Int?,
    val contacts: Int?,
    val customRpc: Int?,
    val sections: Set<BackupSection>? = null
)

data class WalletBackup2(
    val name: String,
    val backup: BackupLocalModule.WalletBackup
)

data class FullBackup(
    val wallets: List<WalletBackup2>?,
    val watchlist: List<String>?,
    val settings: Settings,
    val contacts: BackupLocalModule.BackupCrypto?,
    val sections: List<BackupSection>?,
    val timestamp: Long,
    val version: Int,
    val id: String
)

data class BtcMode(
    @SerializedName("blockchain_type_id")
    val blockchainTypeId: String,
    @SerializedName("restore_mode")
    val restoreMode: String,
    @SerializedName("sort_mode")
    val sortMode: String
)

data class EvmSyncSourceBackup(
    @SerializedName("blockchain_type_id")
    val blockchainTypeId: String,
    val url: String,
    val auth: BackupLocalModule.BackupCrypto?,
    // Only on selected sources. Nullable: absent in older backups, which must not decide the
    // setting on restore.
    @SerializedName("auto_select")
    val autoSelect: Boolean? = null,
)

data class EvmSyncSources(
    val selected: List<EvmSyncSourceBackup>,
    val custom: List<EvmSyncSourceBackup>
)

data class SolanaSyncSource(
    @SerializedName("blockchain_type_id")
    val blockchainTypeId: String,
    val name: String
)

data class ThorchainSyncSource(
    @SerializedName("blockchain_type_id")
    val blockchainTypeId: String,
    val name: String
)

data class MoneroNodeBackup(
    @SerializedName("blockchain_type_id")
    val blockchainTypeId: String,
    val url: String,
    val login: String?,
    val password: BackupLocalModule.BackupCrypto?,
    val trusted: Boolean,
)

data class MoneroNodes(
    val selected: List<MoneroNodeBackup>,
    val custom: List<MoneroNodeBackup>,
    // Nullable: absent in backups made before Auto-Select was included, which must not
    // override the device's current setting on restore.
    @SerializedName("auto_select")
    val autoSelect: Boolean? = null,
)

data class ZanoNodeBackup(
    @SerializedName("blockchain_type_id")
    val blockchainTypeId: String,
    val url: String,
)

data class ZanoNodes(
    val selected: List<ZanoNodeBackup>,
    val custom: List<ZanoNodeBackup>,
    // Nullable: absent in backups made before Auto-Select was included.
    @SerializedName("auto_select")
    val autoSelect: Boolean? = null,
)

data class ZcashEndpointBackup(
    @SerializedName("blockchain_type_id")
    val blockchainTypeId: String,
    val url: String,
)

data class ZcashEndpoints(
    val selected: List<ZcashEndpointBackup>,
    val custom: List<ZcashEndpointBackup>,
    @SerializedName("auto_select")
    val autoSelect: Boolean? = null,
)

data class RsiBackup(
    val period: Int,
    val enabled: Boolean
)

data class MaBackup(
    val type: String,
    val period: Int,
    val enabled: Boolean
)

data class MacdBackup(
    val fast: Int,
    val slow: Int,
    val signal: Int,
    val enabled: Boolean
)

data class ChartIndicators(
    val rsi: List<RsiBackup>,
    val ma: List<MaBackup>,
    val macd: List<MacdBackup>
)

data class Settings(
    @SerializedName("balance_primary_value")
    val balanceViewType: BalanceViewType,
    @SerializedName("app_icon")
    val appIcon: String,
    @SerializedName("theme_mode")
    val currentTheme: ThemeType,
    @SerializedName("indicators_shown")
    val chartIndicatorsEnabled: Boolean,
    @SerializedName("indicators")
    val chartIndicators: ChartIndicators,
    @SerializedName("balance_auto_hide")
    val balanceAutoHidden: Boolean,
    @SerializedName("conversion_token_query_id")
    val conversionTokenQueryId: String?,
    val language: String,
    @SerializedName("launch_screen")
    val launchScreen: LaunchPage,
    @SerializedName("show_market")
    val marketsTabEnabled: Boolean,
    @SerializedName("balance_hide_buttons")
    val balanceHideButtons: Boolean?,
    @SerializedName("currency")
    val baseCurrency: String,

    @SerializedName("btc_modes")
    val btcModes: List<BtcMode>,
    @SerializedName("price_change_mode")
    val priceChangeMode: PriceChangeInterval?,
    @SerializedName("evm_sync_sources")
    val evmSyncSources: EvmSyncSources,
    @SerializedName("solana_sync_source")
    val solanaSyncSource: SolanaSyncSource?,
    @SerializedName("thorchain_sync_source")
    val thorchainSyncSource: ThorchainSyncSource?,
    @SerializedName("monero_nodes")
    val moneroNodes: MoneroNodes?,
    @SerializedName("zano_nodes")
    val zanoNodes: ZanoNodes?,
    @SerializedName("zcash_endpoints")
    val zcashEndpoints: ZcashEndpoints?,
    /** Share UI data preference; null in backups created before this field existed. */
    @SerializedName("ui_stats_enabled")
    val uiStatsEnabled: Boolean?
)

sealed class RestoreException(message: String) : Exception(message) {
    object EncryptionKeyException : RestoreException("Couldn't get key from passphrase.")
    object InvalidPasswordException : RestoreException(Translator.getString(R.string.ImportBackupFile_Error_InvalidPassword))
}
