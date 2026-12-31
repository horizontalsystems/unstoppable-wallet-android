package io.horizontalsystems.walletkit.core

import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.util.Log
import androidx.preference.PreferenceManager
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.decode.GifDecoder
import coil.decode.ImageDecoderDecoder
import coil.decode.SvgDecoder
import io.horizontalsystems.walletkit.BuildConfig
import io.horizontalsystems.walletkit.CoreApp
import io.horizontalsystems.walletkit.ICoreApp
import io.horizontalsystems.walletkit.core.chain.ChainRegistry
import io.horizontalsystems.walletkit.core.factories.AccountFactory
import io.horizontalsystems.walletkit.core.factories.AdapterFactory
import io.horizontalsystems.walletkit.core.managers.AccountCleaner
import io.horizontalsystems.walletkit.core.managers.AccountManager
import io.horizontalsystems.walletkit.core.managers.ActionCompletedDelegate
import io.horizontalsystems.walletkit.core.managers.AdapterManager
import io.horizontalsystems.walletkit.core.managers.AppVersionManager
import io.horizontalsystems.walletkit.core.managers.BackupManager
import io.horizontalsystems.walletkit.core.managers.BalanceHiddenManager
import io.horizontalsystems.walletkit.core.managers.BaseTokenManager
import io.horizontalsystems.walletkit.core.managers.BtcBlockchainManager
import io.horizontalsystems.walletkit.core.managers.CoinManager
import io.horizontalsystems.walletkit.core.managers.ConnectivityManager
import io.horizontalsystems.walletkit.core.managers.CurrencyManager
import io.horizontalsystems.walletkit.core.managers.DonationShowManager
import io.horizontalsystems.walletkit.core.managers.EvmBlockchainManager
import io.horizontalsystems.walletkit.core.managers.EvmLabelManager
import io.horizontalsystems.walletkit.core.managers.EvmSyncSourceManager
import io.horizontalsystems.walletkit.core.managers.KeyStoreCleaner
import io.horizontalsystems.walletkit.core.managers.LanguageManager
import io.horizontalsystems.walletkit.core.managers.LocalStorageManager
import io.horizontalsystems.walletkit.core.managers.MarketFavoritesManager
import io.horizontalsystems.walletkit.core.managers.MarketKitWrapper
import io.horizontalsystems.walletkit.core.managers.MigrationManager
import io.horizontalsystems.walletkit.core.managers.MoneroNodeManager
import io.horizontalsystems.walletkit.core.managers.NetworkManager
import io.horizontalsystems.walletkit.core.managers.NumberFormatter
import io.horizontalsystems.walletkit.core.managers.PaidActionSettingsManager
import io.horizontalsystems.walletkit.core.managers.PasskeyManager
import io.horizontalsystems.walletkit.core.managers.PriceManager
import io.horizontalsystems.walletkit.core.managers.RateAppManager
import io.horizontalsystems.walletkit.core.managers.RecentAddressManager
import io.horizontalsystems.walletkit.core.managers.ReleaseNotesManager
import io.horizontalsystems.walletkit.core.managers.RestoreSettingsManager
import io.horizontalsystems.walletkit.core.managers.SpamManager
import io.horizontalsystems.marketkit.models.BlockchainType
import io.horizontalsystems.walletkit.core.managers.SystemInfoManager
import io.horizontalsystems.walletkit.core.managers.TokenAutoEnableManager
import io.horizontalsystems.walletkit.core.managers.TorManager
import io.horizontalsystems.walletkit.core.managers.TransactionAdapterManager
import io.horizontalsystems.walletkit.core.managers.UserManager
import io.horizontalsystems.walletkit.core.managers.WalletActivator
import io.horizontalsystems.walletkit.core.managers.WalletManager
import io.horizontalsystems.walletkit.core.managers.WalletStorage
import io.horizontalsystems.walletkit.core.managers.WordsManager
import io.horizontalsystems.walletkit.core.managers.ZanoNodeManager
import io.horizontalsystems.walletkit.core.managers.ZcashLightWalletEndpointManager
import io.horizontalsystems.walletkit.core.managers.StalledSyncWatcher
import io.horizontalsystems.walletkit.core.providers.EvmLabelProvider
import io.horizontalsystems.walletkit.core.providers.FeeTokenProvider
import io.horizontalsystems.walletkit.core.providers.IAppConfigProvider
import io.horizontalsystems.walletkit.core.stats.StatsManager
import io.horizontalsystems.walletkit.core.signing.AccountPublicKeyManager
import io.horizontalsystems.walletkit.core.signing.AccountSigningKeys
import io.horizontalsystems.walletkit.core.signing.IAccountSecretExporter
import io.horizontalsystems.walletkit.core.signing.ISignerProvider
import io.horizontalsystems.walletkit.core.signing.Signing
import io.horizontalsystems.walletkit.core.signing.publicKeyRequests
import io.horizontalsystems.walletkit.core.storage.AccountsStorage
import io.horizontalsystems.walletkit.core.storage.AppDatabase
import io.horizontalsystems.walletkit.core.storage.BlockchainSettingsStorage
import io.horizontalsystems.walletkit.core.storage.EnabledWalletsStorage
import io.horizontalsystems.walletkit.core.storage.EvmSyncSourceStorage
import io.horizontalsystems.walletkit.core.storage.MoneroNodeStorage
import io.horizontalsystems.walletkit.core.storage.RestoreSettingsStorage
import io.horizontalsystems.walletkit.core.storage.ScannedTransactionStorage
import io.horizontalsystems.walletkit.core.storage.ZanoNodeStorage
import io.horizontalsystems.walletkit.core.storage.ZcashEndpointStorage
import io.horizontalsystems.walletkit.modules.backuplocal.fullbackup.BackupProvider
import io.horizontalsystems.walletkit.modules.balance.BalanceViewTypeManager
import io.horizontalsystems.walletkit.modules.chart.ChartIndicatorManager
import io.horizontalsystems.walletkit.modules.contacts.ContactsRepository
import io.horizontalsystems.walletkit.modules.market.favorites.MarketFavoritesMenuService
import io.horizontalsystems.walletkit.modules.market.topplatforms.TopPlatformsRepository
import io.horizontalsystems.walletkit.modules.multiswap.history.SwapRecordManager
import io.horizontalsystems.walletkit.modules.multiswap.history.SwapSyncService
import io.horizontalsystems.walletkit.modules.multiswap.providers.MultiSwapProviderRegistry
import io.horizontalsystems.walletkit.modules.multiswap.providers.SwapProviderInfoManager
import io.horizontalsystems.walletkit.modules.multiswap.providers.USwapAssetCatalog
import io.horizontalsystems.walletkit.modules.privatesend.PrivateSendManager
import io.horizontalsystems.walletkit.modules.opencryptopay.OcpProofSubmissionWorker
import io.horizontalsystems.walletkit.modules.pin.PinComponent
import io.horizontalsystems.walletkit.modules.pin.core.LockGate
import io.horizontalsystems.walletkit.modules.pin.core.PinDbStorage
import io.horizontalsystems.walletkit.modules.roi.RoiManager
import io.horizontalsystems.walletkit.modules.settings.appearance.AppIconService
import io.horizontalsystems.walletkit.modules.settings.appearance.LaunchScreenService
import io.horizontalsystems.walletkit.modules.theme.ThemeService
import io.horizontalsystems.walletkit.modules.walletconnect.WCDelegate
import io.horizontalsystems.walletkit.modules.walletconnect.WCManager
import io.horizontalsystems.walletkit.modules.walletconnect.WCSessionManager
import io.horizontalsystems.walletkit.modules.walletconnect.IWCWalletRequestHandler
import io.horizontalsystems.walletkit.modules.walletconnect.storage.WCSessionStorage
import io.horizontalsystems.walletkit.security.EncryptionManager
import io.horizontalsystems.walletkit.security.KeyStoreManager
import io.horizontalsystems.walletkit.widgets.MarketWidgetManager
import io.horizontalsystems.walletkit.widgets.MarketWidgetRepository
import io.horizontalsystems.walletkit.widgets.MarketWidgetWorker
import io.horizontalsystems.dapp.core.DAppInitParams
import io.horizontalsystems.dapp.core.DAppManager
import io.horizontalsystems.hdwalletkit.Mnemonic
import io.horizontalsystems.subscriptions.core.UserSubscriptionManager
import io.reactivex.plugins.RxJavaPlugins
import io.horizontalsystems.walletkit.ui.helpers.TextHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.async
import kotlinx.coroutines.CancellationException
import timber.log.Timber
import java.security.MessageDigest
import java.util.logging.Level
import java.util.logging.Logger
import androidx.work.Configuration as WorkConfiguration
import io.horizontalsystems.walletkit.modules.settings.privacy.tor.TorStatus
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filter

abstract class App : CoreApp(), WorkConfiguration.Provider, ImageLoaderFactory {

    companion object : ICoreApp by CoreApp {
        lateinit var backgroundManager: BackgroundManager
        lateinit var preferences: SharedPreferences
        lateinit var localStorage: ILocalStorage
        lateinit var marketStorage: IMarketStorage
        lateinit var torKitManager: ITorManager
        lateinit var restoreSettingsStorage: IRestoreSettingsStorage
        lateinit var currencyManager: CurrencyManager
        lateinit var languageManager: LanguageManager

        lateinit var blockchainSettingsStorage: BlockchainSettingsStorage
        lateinit var evmSyncSourceStorage: EvmSyncSourceStorage
        lateinit var btcBlockchainManager: BtcBlockchainManager
        lateinit var wordsManager: WordsManager
        lateinit var networkManager: INetworkManager
        lateinit var appConfigProvider: IAppConfigProvider
        lateinit var adapterManager: IAdapterManager
        lateinit var transactionAdapterManager: TransactionAdapterManager
        lateinit var walletManager: WalletManager
        lateinit var walletActivator: WalletActivator
        lateinit var passkeyManager: PasskeyManager
        lateinit var tokenAutoEnableManager: TokenAutoEnableManager
        lateinit var walletStorage: IWalletStorage
        lateinit var accountManager: IAccountManager
        lateinit var accountPublicKeyManager: AccountPublicKeyManager
        lateinit var signerProvider: ISignerProvider
        lateinit var accountSigningKeys: AccountSigningKeys
        lateinit var secretExporter: IAccountSecretExporter
        lateinit var userManager: UserManager
        lateinit var accountFactory: IAccountFactory
        lateinit var backupManager: IBackupManager

        lateinit var connectivityManager: ConnectivityManager
        lateinit var stalledSyncWatcher: StalledSyncWatcher
        lateinit var appDatabase: AppDatabase
        lateinit var accountsStorage: IAccountsStorage
        lateinit var enabledWalletsStorage: IEnabledWalletStorage
        lateinit var numberFormatter: IAppNumberFormatter
        lateinit var feeCoinProvider: FeeTokenProvider
        lateinit var accountCleaner: IAccountCleaner
        lateinit var rateAppManager: IRateAppManager
        lateinit var coinManager: ICoinManager
        lateinit var wcSessionManager: WCSessionManager
        lateinit var wcManager: WCManager
        lateinit var lockGate: LockGate
        var wcWalletRequestHandler: IWCWalletRequestHandler? = null
        lateinit var marketFavoritesManager: MarketFavoritesManager
        lateinit var marketKit: MarketKitWrapper
        lateinit var priceManager: PriceManager
        lateinit var releaseNotesManager: ReleaseNotesManager
        lateinit var donationShowManager: DonationShowManager
        lateinit var restoreSettingsManager: RestoreSettingsManager
        lateinit var evmSyncSourceManager: EvmSyncSourceManager
        lateinit var evmBlockchainManager: EvmBlockchainManager
        lateinit var moneroNodeManager: MoneroNodeManager
        lateinit var moneroNodeStorage: MoneroNodeStorage
        lateinit var zanoNodeStorage: ZanoNodeStorage
        lateinit var zanoNodeManager: ZanoNodeManager
        lateinit var zcashEndpointStorage: ZcashEndpointStorage
        lateinit var zcashEndpointManager: ZcashLightWalletEndpointManager
        lateinit var evmLabelManager: EvmLabelManager
        lateinit var baseTokenManager: BaseTokenManager
        lateinit var balanceViewTypeManager: BalanceViewTypeManager
        lateinit var balanceHiddenManager: BalanceHiddenManager
        lateinit var marketWidgetManager: MarketWidgetManager
        lateinit var marketWidgetRepository: MarketWidgetRepository
        lateinit var contactsRepository: ContactsRepository
        lateinit var chartIndicatorManager: ChartIndicatorManager
        lateinit var backupProvider: BackupProvider
        lateinit var scannedTransactionStorage: ScannedTransactionStorage
        lateinit var spamManager: SpamManager
        lateinit var statsManager: StatsManager
        lateinit var recentAddressManager: RecentAddressManager
        lateinit var roiManager: RoiManager
        lateinit var appIconService: AppIconService
        lateinit var paidActionSettingsManager: PaidActionSettingsManager
        lateinit var swapRecordManager: SwapRecordManager
        lateinit var swapSyncService: SwapSyncService
        lateinit var swapProviderInfoManager: SwapProviderInfoManager
        lateinit var uSwapAssetCatalog: USwapAssetCatalog
        lateinit var privateSendManager: PrivateSendManager
        var trialExpired: Boolean = false
    }

    private val coroutineScope = CoroutineScope(Dispatchers.Default)

    /**
     * Supplies the app/flavor-specific configuration. Implemented by the concrete
     * Application in :app (which owns the BuildConfig-backed AppConfigProvider).
     */
    protected abstract fun createAppConfigProvider(localStorage: ILocalStorage): IAppConfigProvider

    /**
     * Registers optional-chain plugins into [ChainRegistry]. Called during onCreate after
     * core storages/managers are ready but before adapters and wallet loading start.
     * Subclasses register the chains their app ships (e.g. ZanoChainPlugin).
     */
    protected open fun registerChainPlugins() = Unit

    /**
     * Wires app-wide managers and DI, including [BackupProvider] with [statsManager]
     * so full backup/restore can persist the Share UI data preference.
     */
    override fun onCreate() {
        super.onCreate()

        // Debug builds run LeakCanary's heap analysis in a separate process, which also
        // creates this Application. Starting the wallet there would sync kits and open
        // databases a second time, so only the main process initializes.
        if (getProcessName() != packageName) return

        if (!BuildConfig.DEBUG) {
            //Disable logging for lower levels in Release build
            Logger.getLogger("").level = Level.SEVERE
        }

        // The app code no longer uses RxJava, but WalletConnect's Scarlet still ships it
        // transitively; without a global handler an undeliverable Rx error crashes the app.
        RxJavaPlugins.setErrorHandler { e: Throwable? ->
            Log.w("RxJava ErrorHandler", e)
        }

        instance = this
        preferences = PreferenceManager.getDefaultSharedPreferences(applicationContext)

        LocalStorageManager(preferences).apply {
            localStorage = this
            pinSettingsStorage = this
            lockoutStorage = this
            thirdKeyboardStorage = this
            marketStorage = this
        }

        paidActionSettingsManager = PaidActionSettingsManager(localStorage)

        val appConfig = createAppConfigProvider(localStorage)
        appConfigProvider = appConfig

        backgroundManager = BackgroundManager()

        torKitManager = TorManager(instance, localStorage, backgroundManager)

        marketKit = MarketKitWrapper(
            context = this,
            hsApiBaseUrl = appConfig.marketApiBaseUrl,
            hsApiKey = appConfig.marketApiKey,
            newsApiKey = "",
        )

        priceManager = PriceManager(localStorage)

        appDatabase = AppDatabase.getInstance(this)

        blockchainSettingsStorage = BlockchainSettingsStorage(appDatabase)
        evmSyncSourceStorage = EvmSyncSourceStorage(appDatabase)
        evmSyncSourceManager = EvmSyncSourceManager(appConfigProvider, blockchainSettingsStorage, evmSyncSourceStorage)

        btcBlockchainManager = BtcBlockchainManager(blockchainSettingsStorage, marketKit)

        accountsStorage = AccountsStorage(appDatabase)
        restoreSettingsStorage = RestoreSettingsStorage(appDatabase)

        restoreSettingsManager = RestoreSettingsManager(restoreSettingsStorage)

        AppLog.logsDao = appDatabase.logsDao()

        accountCleaner = AccountCleaner()
        accountPublicKeyManager = AccountPublicKeyManager(
            dao = appDatabase.accountPublicKeysDao(),
            runInTransaction = { appDatabase.runInTransaction(it) },
            publicKeyRequests = { ChainRegistry.publicKeyRequests(it) },
            log = { AppLog.info("Signing", it) },
        )
        val signing = Signing(appDatabase.accountsDao()::getRecord, accountPublicKeyManager)
        signerProvider = signing.signerProvider
        accountSigningKeys = AccountSigningKeys(signerProvider, accountPublicKeyManager)
        secretExporter = signing.secretExporter

        accountManager = AccountManager(
            accountsStorage,
            accountCleaner,
            onWalletAdded = { if (!localStorage.mainShowedOnce) localStorage.mainShowedOnce = true },
            publicKeyManager = accountPublicKeyManager,
            onAccountRemoved = signing::removePendingRequests,
        )
        userManager = UserManager(accountManager)

        enabledWalletsStorage = EnabledWalletsStorage(appDatabase)
        walletStorage = WalletStorage(marketKit, enabledWalletsStorage)

        walletManager = WalletManager(accountManager, walletStorage)

        moneroNodeStorage = MoneroNodeStorage(appDatabase)
        moneroNodeManager = MoneroNodeManager(blockchainSettingsStorage, moneroNodeStorage, marketKit)
        zanoNodeStorage = ZanoNodeStorage(appDatabase)
        zanoNodeManager = ZanoNodeManager(blockchainSettingsStorage, zanoNodeStorage, marketKit)
        registerChainPlugins()
        zcashEndpointStorage = ZcashEndpointStorage(appDatabase)
        zcashEndpointManager = ZcashLightWalletEndpointManager(blockchainSettingsStorage, zcashEndpointStorage, marketKit)
        coinManager = CoinManager(marketKit, walletManager)



        wordsManager = WordsManager(Mnemonic())
        networkManager = NetworkManager()
        accountFactory = AccountFactory(accountManager, userManager)
        backupManager = BackupManager(accountManager)


        KeyStoreManager(
            keyAlias = "MASTER_KEY",
            keyStoreCleaner = KeyStoreCleaner(localStorage, accountManager, walletManager),
            logger = AppLogger("key-store")
        ).apply {
            keyStoreManager = this
            keyProvider = this
        }

        encryptionManager = EncryptionManager(keyProvider)

        walletActivator = WalletActivator(walletManager, restoreSettingsManager, marketKit::token)
        passkeyManager = PasskeyManager()
        tokenAutoEnableManager = TokenAutoEnableManager(appDatabase.tokenAutoEnabledBlockchainDao(), appConfig.autoEnableTokensOnReceive)

        scannedTransactionStorage = ScannedTransactionStorage(appDatabase.scannedTransactionDao())
        contactsRepository = ContactsRepository(marketKit)
        recentAddressManager = RecentAddressManager(accountManager, appDatabase.recentAddressDao(), ActionCompletedDelegate)
        swapRecordManager = SwapRecordManager(accountManager, appDatabase.swapRecordDao())
        swapSyncService = SwapSyncService(swapRecordManager, appConfigProvider)
        swapProviderInfoManager = SwapProviderInfoManager(appConfigProvider, localStorage)
        uSwapAssetCatalog = USwapAssetCatalog(appConfigProvider, localStorage, appDatabase.swapProviderAssetDao())
        privateSendManager = PrivateSendManager(MultiSwapProviderRegistry.uswap, swapProviderInfoManager, uSwapAssetCatalog)
        evmBlockchainManager = EvmBlockchainManager(marketKit)






        systemInfoManager = SystemInfoManager(appConfigProvider)

        languageManager = LanguageManager()
        currencyManager = CurrencyManager(localStorage, appConfigProvider)
        numberFormatter = NumberFormatter(languageManager)

        connectivityManager = ConnectivityManager(backgroundManager)
        stalledSyncWatcher = StalledSyncWatcher(coroutineScope)

        evmLabelManager = EvmLabelManager(
            EvmLabelProvider(),
            appDatabase.evmAddressLabelDao(),
            appDatabase.evmMethodLabelDao(),
            appDatabase.syncerStateDao()
        )

        val adapterFactory = AdapterFactory(
            context = instance,
            evmBlockchainManager = evmBlockchainManager,
            evmSyncSourceManager = evmSyncSourceManager,
            backgroundManager = backgroundManager,
            restoreSettingsManager = restoreSettingsManager,
            coinManager = coinManager,
            evmLabelManager = evmLabelManager,
            localStorage = localStorage,
        )
        adapterManager = AdapterManager(
            walletManager,
            adapterFactory,
            evmBlockchainManager,
        )
        transactionAdapterManager = TransactionAdapterManager(adapterManager, adapterFactory)
        spamManager = SpamManager(localStorage, scannedTransactionStorage, contactsRepository, transactionAdapterManager)

        feeCoinProvider = FeeTokenProvider(marketKit)

        pinComponent = PinComponent(
            context = this,
            pinSettingsStorage = pinSettingsStorage,
            userManager = userManager,
            pinDbStorage = PinDbStorage(appDatabase.pinDao()),
            backgroundManager = backgroundManager,
            localStorage = localStorage
        )

        lockGate = LockGate(
            isLockedFlow = pinComponent.isLockedFlow,
            marketsTabEnabledFlow = localStorage.marketsTabEnabledFlow,
            // Main.immediate: the held navigation action touches the nav back stack.
            scope = CoroutineScope(Dispatchers.Main.immediate + SupervisorJob())
        )

        statsManager = StatsManager(appDatabase.statsDao(), localStorage, marketKit, appConfigProvider, backgroundManager)

        rateAppManager = RateAppManager(walletManager, adapterManager, localStorage)

        wcManager = WCManager(accountManager, pinComponent)
        ChainRegistry.all.forEach { plugin ->
            plugin.wcHandlers().forEach(wcManager::addWcHandler)
        }
        wcWalletRequestHandler = ChainRegistry.all.firstNotNullOfOrNull { it.wcWalletRequestHandler() }

        marketWidgetManager = MarketWidgetManager()
        marketFavoritesManager = MarketFavoritesManager(appDatabase, localStorage, marketWidgetManager)

        marketWidgetRepository = MarketWidgetRepository(
            marketKit,
            marketFavoritesManager,
            MarketFavoritesMenuService(localStorage, marketWidgetManager),
            TopPlatformsRepository(marketKit),
            currencyManager
        )

        releaseNotesManager = ReleaseNotesManager(systemInfoManager, localStorage, appConfigProvider)
        donationShowManager = DonationShowManager(localStorage)

        setAppTheme()

        DAppManager.initialize(
            params = DAppInitParams(
                application = this,
                projectId = appConfig.walletConnectProjectId,
                relayServerUrl = "wss://${appConfig.walletConnectUrl}?projectId=${appConfig.walletConnectProjectId}",
                appName = appConfig.walletConnectAppMetaDataName,
                appUrl = appConfig.walletConnectAppMetaDataUrl,
                appIcon = appConfig.walletConnectAppMetaDataIcon,
            ),
            callback = WCDelegate,
        )

        wcSessionManager = WCSessionManager(accountManager, WCSessionStorage(appDatabase))

        baseTokenManager = BaseTokenManager(coinManager, localStorage)
        balanceViewTypeManager = BalanceViewTypeManager(localStorage)
        balanceHiddenManager = BalanceHiddenManager(localStorage, backgroundManager)

        chartIndicatorManager = ChartIndicatorManager(appDatabase.chartIndicatorSettingsDao(), localStorage)

        appIconService = AppIconService(localStorage)

        backupProvider = BackupProvider(
            localStorage = localStorage,
            languageManager = languageManager,
            walletStorage = enabledWalletsStorage,
            settingsManager = restoreSettingsManager,
            accountManager = accountManager,
            accountFactory = accountFactory,
            walletManager = walletManager,
            restoreSettingsManager = restoreSettingsManager,
            blockchainSettingsStorage = blockchainSettingsStorage,
            evmBlockchainManager = evmBlockchainManager,
            marketFavoritesManager = marketFavoritesManager,
            balanceViewTypeManager = balanceViewTypeManager,
            appIconService = appIconService,
            themeService = ThemeService(localStorage),
            chartIndicatorManager = chartIndicatorManager,
            chartIndicatorSettingsDao = appDatabase.chartIndicatorSettingsDao(),
            balanceHiddenManager = balanceHiddenManager,
            baseTokenManager = baseTokenManager,
            launchScreenService = LaunchScreenService(localStorage),
            currencyManager = currencyManager,
            btcBlockchainManager = btcBlockchainManager,
            evmSyncSourceManager = evmSyncSourceManager,
            moneroNodeManager = moneroNodeManager,
            moneroNodeStorage = moneroNodeStorage,
            zanoNodeManager = zanoNodeManager,
            zanoNodeStorage = zanoNodeStorage,
            zcashEndpointManager = zcashEndpointManager,
            zcashEndpointStorage = zcashEndpointStorage,
            contactsRepository = contactsRepository,
            statsManager = statsManager
        )

        roiManager = RoiManager(localStorage)

        if (BuildConfig.DEBUG) {
            Timber.plant(Timber.DebugTree())
        }
        startTasks()
    }

    override fun newImageLoader(): ImageLoader {
        val cacheDir = java.io.File(cacheDir, "http_cache")
        val okHttpClient = okhttp3.OkHttpClient.Builder()
            .cache(okhttp3.Cache(cacheDir, 10L * 1024 * 1024)) // 10 MB
            .addNetworkInterceptor(NotFoundCacheInterceptor())
            .build()

        return ImageLoader.Builder(this)
            .crossfade(true)
            .okHttpClient(okHttpClient)
            .respectCacheHeaders(true)
            .components {
                add(SvgDecoder.Factory())
                if (Build.VERSION.SDK_INT >= 28) {
                    add(ImageDecoderDecoder.Factory())
                } else {
                    add(GifDecoder.Factory())
                }
            }
            .build()
    }

    private fun setAppTheme() {
        localStorage.currentTheme.applyNightMode(this)
    }

    override val workManagerConfiguration: androidx.work.Configuration
        get() = if (BuildConfig.DEBUG) {
            WorkConfiguration.Builder()
                .setMinimumLoggingLevel(Log.DEBUG)
                .build()
        } else {
            WorkConfiguration.Builder()
                .setMinimumLoggingLevel(Log.ERROR)
                .build()
        }

    override fun localizedContext(): Context {
        return localeAwareContext(this)
    }

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(localeAwareContext(base))
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        localeAwareContext(this)
    }

    override val isSwapEnabled = true

    override fun getApplicationSignatures() = try {
        val signatureList = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val signingInfo = packageManager.getPackageInfo(
                packageName,
                PackageManager.GET_SIGNING_CERTIFICATES
            ).signingInfo

            when {
                signingInfo?.hasMultipleSigners() == true -> signingInfo.apkContentsSigners // Send all with apkContentsSigners
                else -> signingInfo?.signingCertificateHistory // Send one with signingCertificateHistory
            }
        } else {
            @Suppress("DEPRECATION")
            packageManager.getPackageInfo(packageName, PackageManager.GET_SIGNATURES).signatures
        }

        signatureList?.map {
            val digest = MessageDigest.getInstance("SHA")
            digest.update(it.toByteArray())
            digest.digest()
        } ?: emptyList()
    } catch (e: Exception) {
        // Handle error
        emptyList()
    }

    private fun startTasks() {
        coroutineScope.launch {
            walletManager.start(restoreSettingsManager, btcBlockchainManager, evmBlockchainManager)
            adapterManager.startAdapterManager()
            marketKit.sync()
            rateAppManager.onAppLaunch()
            pinComponent.initDefaultPinLevel()
            accountManager.clearAccounts()
            wcSessionManager.start()
            swapSyncService.start()
            // Fire-and-forget like the neighbouring starts: nothing below depends on it, and
            // awaiting it would hold the rest of startup behind a network round trip. Guarded
            // because this scope has no SupervisorJob — a failure here would cancel the
            // remaining startup work.
            launch {
                try {
                    privateSendManager.sync()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    Timber.e(e, "Private send sync failed")
                }
            }

            AppVersionManager(systemInfoManager, localStorage).apply { storeAppVersion() }

            if (MarketWidgetWorker.hasEnabledWidgets(instance)) {
                MarketWidgetWorker.enqueueWork(instance)
            } else {
                MarketWidgetWorker.cancel(instance)
            }

            appDatabase.ocpPaymentDao().getPending().forEach { record ->
                OcpProofSubmissionWorker.enqueue(instance, record.txHash)
            }

            evmLabelManager.sync()
            contactsRepository.initialize()
            trialExpired = !UserSubscriptionManager.hasFreeTrial()
            appIconService.validateAndFixCurrentIcon()
        }

        // A node can also die mid-session, foreground or background; watch for a sync that
        // stays stalled and let the chain re-pick. Started independently of onAppStart below:
        // its first tick is 30s out and chains still resolving have no adapters to report.
        stalledSyncWatcher.start()

        coroutineScope.launch {
            // If Auto-Select is enabled, pick the fastest reachable node at startup so the wallet
            // syncs through it without opening the node screen. Adapters start on the stored node
            // right away; a probe that finds a faster one saves it, which rebuilds that chain's
            // adapter once through walletReloadTrigger. Hooks run concurrently so one chain's
            // probe cannot delay another's, and each probe caps itself.
            supervisorScope {
                ChainRegistry.all.map { plugin ->
                    async {
                        try {
                            plugin.onAppStart()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Throwable) {
                            Timber.e(e, "Chain plugin %s onAppStart failed", plugin.blockchainType.uid)
                        }
                    }
                }.awaitAll()
            }
        }

        coroutineScope.launch {
            backgroundManager.stateFlow.collect { state ->
                when (state) {
                    BackgroundManagerState.EnterForeground -> {
                        UserSubscriptionManager.onResume()
                        // A copied secret whose lifetime ran out while the app was away could not
                        // be cleared from the background — only the foreground app may write to
                        // the clipboard — so it is cleared on the way back in.
                        TextHelper.clearSecretIfExpired()

                        // A node can die while the app is away; give each chain a chance to
                        // recover (Monero/Zcash Auto-Select re-pick a reachable node here).
                        ChainRegistry.all.forEach { plugin ->
                            try {
                                plugin.onEnterForeground()
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Throwable) {
                                Timber.e(e, "Chain plugin %s onEnterForeground failed", plugin.blockchainType.uid)
                            }
                        }
                    }

                    BackgroundManagerState.EnterBackground -> UserSubscriptionManager.pause()
                }
            }
        }

        if (torKitManager.isTorEnabled) {
            // Kits start before Tor can carry traffic and give up on their first requests, so
            // each time Tor connects (at launch, on return or after a retry) they get a fresh
            // attempt, and those that failed on still cold circuits one more
            coroutineScope.launch {
                torKitManager.torStatusFlow.filter { it == TorStatus.Connected }.collectLatest {
                    // A failure here must not end the collector, or later connects recover nothing
                    try {
                        adapterManager.refresh()
                        delay(TorManager.WARM_UP_MILLIS)
                        val failed = walletManager.activeWallets
                            .filter { adapterManager.getBalanceAdapterForWallet(it)?.balanceState is AdapterState.NotSynced }
                        if (failed.isNotEmpty()) {
                            torKitManager.newCircuits()
                            failed.forEach { adapterManager.refreshByWallet(it) }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Throwable) {
                        Timber.e(e, "Refreshing kits after Tor connected failed")
                    }
                }
            }
        }

        coroutineScope.launch(Dispatchers.IO) {
            delay(3000)
            val migrationManager = MigrationManager(localStorage)
            migrationManager.runMigrations()
        }
    }
}

/**
 * OkHttp network interceptor that makes 404 responses cacheable for 24 hours.
 * Without this, 404s have no cache headers and are re-fetched every time.
 * This avoids repeated network requests for missing images (e.g. coin icons),
 * allowing the app to skip straight to the alternative URL on subsequent loads.
 */
private class NotFoundCacheInterceptor : okhttp3.Interceptor {
    override fun intercept(chain: okhttp3.Interceptor.Chain): okhttp3.Response {
        val response = chain.proceed(chain.request())
        if (response.code == 404) {
            return response.newBuilder()
                .header("Cache-Control", "public, max-age=86400")
                .removeHeader("Pragma")
                .build()
        }
        return response
    }
}
