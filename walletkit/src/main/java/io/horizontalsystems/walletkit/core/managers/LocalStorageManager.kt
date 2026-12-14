package io.horizontalsystems.walletkit.core.managers

import android.annotation.SuppressLint
import android.content.SharedPreferences
import androidx.core.content.edit
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import io.horizontalsystems.walletkit.ILockoutStorage
import io.horizontalsystems.walletkit.IPinSettingsStorage
import io.horizontalsystems.walletkit.IThirdKeyboard
import io.horizontalsystems.walletkit.core.ILocalStorage
import io.horizontalsystems.walletkit.core.IMarketStorage
import io.horizontalsystems.walletkit.core.address.AddressCheckType
import io.horizontalsystems.walletkit.entities.AccountType
import io.horizontalsystems.walletkit.entities.AppVersion
import io.horizontalsystems.walletkit.entities.LaunchPage
import io.horizontalsystems.walletkit.entities.SimulateFailSwapMode
import io.horizontalsystems.walletkit.entities.SyncMode
import io.horizontalsystems.walletkit.modules.amount.AmountInputType
import io.horizontalsystems.walletkit.modules.balance.BalanceSortType
import io.horizontalsystems.walletkit.modules.balance.BalanceViewType
import io.horizontalsystems.walletkit.modules.main.MainModule
import io.horizontalsystems.walletkit.modules.market.MarketModule
import io.horizontalsystems.walletkit.modules.market.TimeDuration
import io.horizontalsystems.walletkit.modules.market.favorites.WatchlistSorting
import io.horizontalsystems.walletkit.modules.roi.PerformanceCoin
import io.horizontalsystems.walletkit.modules.settings.appearance.AppIcon
import io.horizontalsystems.walletkit.modules.settings.appearance.PriceChangeInterval
import io.horizontalsystems.walletkit.modules.settings.security.autolock.AutoLockInterval
import io.horizontalsystems.walletkit.modules.theme.ThemeType
import io.horizontalsystems.marketkit.models.HsTimePeriod
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.math.BigDecimal
import java.util.UUID

class LocalStorageManager(
    private val preferences: SharedPreferences
) : ILocalStorage, IPinSettingsStorage, ILockoutStorage, IThirdKeyboard, IMarketStorage {

    private val THIRD_KEYBOARD_WARNING_MSG = "third_keyboard_warning_msg"
    private val SEND_INPUT_TYPE = "send_input_type"
    private val BASE_CURRENCY_CODE = "base_currency_code"
    private val AUTH_TOKEN = "auth_token"
    private val FAILED_ATTEMPTS = "failed_attempts"
    private val LOCKOUT_TIMESTAMP = "lockout_timestamp"
    private val BASE_BITCOIN_PROVIDER = "base_bitcoin_provider"
    private val BASE_LITECOIN_PROVIDER = "base_litecoin_provider"
    private val BASE_ETHEREUM_PROVIDER = "base_ethereum_provider"
    private val BASE_DASH_PROVIDER = "base_dash_provider"
    private val BASE_ZCASH_PROVIDER = "base_zcash_provider"
    private val SYNC_MODE = "sync_mode"
    private val SORT_TYPE = "balance_sort_type"
    private val APP_VERSIONS = "app_versions"
    private val ALERT_NOTIFICATION_ENABLED = "alert_notification"
    private val ENCRYPTION_CHECKER_TEXT = "encryption_checker_text"
    private val BITCOIN_DERIVATION = "bitcoin_derivation"
    private val TOR_ENABLED = "tor_enabled"
    private val APP_LAUNCH_COUNT = "app_launch_count"
    private val RATE_APP_LAST_REQ_TIME = "rate_app_last_req_time"
    private val BALANCE_HIDDEN = "balance_hidden"
    private val TERMS_AGREED = "terms_agreed"
    private val SWAP_TERMS_AGREED = "swap_terms_agreed"
    private val PASSKEY_TERMS_ACCEPTED = "passkey_terms_accepted"
    private val CHECKED_TERMS = "checked_terms"
    private val MARKET_CURRENT_TAB = "market_current_tab"
    private val BIOMETRIC_ENABLED = "biometric_auth_enabled"
    private val PIN = "lock_pin"
    private val MAIN_SHOWED_ONCE = "main_showed_once"
    private val NOTIFICATION_ID = "notification_id"
    private val NOTIFICATION_SERVER_TIME = "notification_server_time"
    private val CURRENT_THEME = "current_theme"
    private val CHANGELOG_SHOWN_FOR_APP_VERSION = "changelog_shown_for_app_version"
    private val IGNORE_ROOTED_DEVICE_WARNING = "ignore_rooted_device_warning"
    private val LAUNCH_PAGE = "launch_page"
    private val APP_ICON = "app_icon"
    private val MAIN_TAB = "main_tab"
    private val MARKET_FAVORITES_SORTING = "market_favorites_sorting"
    private val MARKET_FAVORITES_SHOW_SIGNALS = "market_favorites_show_signals"
    private val MARKET_FAVORITES_TIME_DURATION = "market_favorites_time_duration"
    private val MARKET_FAVORITES_MANUAL_SORTING_ORDER = "market_favorites_manual_sorting_order"
    private val RELAUNCH_BY_SETTING_CHANGE = "relaunch_by_setting_change"
    private val MARKETS_TAB_ENABLED = "markets_tab_enabled"
    private val BALANCE_AUTO_HIDE_ENABLED = "balance_auto_hide_enabled"
    private val NON_RECOMMENDED_ACCOUNT_ALERT_DISMISSED_ACCOUNTS = "non_recommended_account_alert_dismissed_accounts"
    private val PERSONAL_SUPPORT_ENABLED = "personal_support_enabled"
    private val APP_ID = "app_id"
    private val APP_AUTO_LOCK_INTERVAL = "app_auto_lock_interval"
    private val HIDE_SUSPICIOUS_TX = "hide_suspicious_tx"
    private val PIN_RANDOMIZED = "pin_randomized"
    private val UTXO_EXPERT_MODE = "utxo_expert_mode"
    private val RBF_ENABLED = "rbf_enabled"
    private val STATS_SYNC_TIME = "stats_sync_time"
    private val PRICE_CHANGE_INTERVAL = "price_change_interval"
    private val UI_STATS_ENABLED = "ui_stats_enabled"
    private val LAST_MIGRATION_VERSION = "last_migration_version"
    private val ENABLED_PAID_ACTIONS = "enabled_paid_actions"
    private val USWAP_SUSPENSIONS = "uswap_suspensions"
    private val USWAP_SUSPENSIONS_SYNC_TIME = "uswap_suspensions_sync_time"
    private val USWAP_EXECUTION_TYPES = "uswap_execution_types"
    private val USWAP_ROUTE_SCORES = "uswap_route_scores"
    private val PRIVATE_SEND_PROVIDER_IDS = "private_send_provider_ids"
    private val PRIVATE_SEND_PROVIDER_IDS_SYNC_TIME = "private_send_provider_ids_sync_time"

    private val coroutineScope = CoroutineScope(Dispatchers.Default)
    private val _utxoExpertModeEnabledFlow = MutableStateFlow(preferences.getBoolean(UTXO_EXPERT_MODE, false))
    override val utxoExpertModeEnabledFlow = _utxoExpertModeEnabledFlow

    private val _marketSignalsStateChangedFlow =  MutableSharedFlow<Boolean>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    override val marketSignalsStateChangedFlow = _marketSignalsStateChangedFlow

    private val gson by lazy { Gson() }

    override var zcashUnshieldedBalanceAlerts: Map<String, BigDecimal>
        get() {
            val jsonStr = preferences.getString("zcashUnshieldedBalanceAlerts", null) ?: return mapOf()
            val type = object : TypeToken<Map<String, BigDecimal>>() {}.type
            return gson.fromJson(jsonStr, type)
        }
        set(value) {
            val jsonStr = gson.toJson(value)
            preferences.edit { putString("zcashUnshieldedBalanceAlerts", jsonStr) }
        }

    override var chartIndicatorsEnabled: Boolean
        get() = preferences.getBoolean("chartIndicatorsEnabled", false)
        set(enabled) {
            preferences.edit().putBoolean("chartIndicatorsEnabled", enabled).apply()
        }

    override var amountInputType: AmountInputType?
        get() = preferences.getString(SEND_INPUT_TYPE, null)?.let {
            try {
                AmountInputType.valueOf(it)
            } catch (e: IllegalArgumentException) {
                null
            }
        }
        set(value) {
            val editor = preferences.edit()
            when (value) {
                null -> editor.remove(SEND_INPUT_TYPE).apply()
                else -> editor.putString(SEND_INPUT_TYPE, value.name).apply()
            }
        }

    override var marketSearchRecentCoinUids: List<String>
        get() = preferences.getString("marketSearchRecentCoinUids", null)?.split(",") ?: listOf()
        set(value) {
            preferences.edit().putString("marketSearchRecentCoinUids", value.joinToString(",")).apply()
        }

    override var swapRecentTokenQueryIds: List<String>
        get() = preferences.getString("swapRecentTokenQueryIds", null)
            ?.split(",")?.filter { it.isNotBlank() } ?: listOf()
        set(value) {
            preferences.edit { putString("swapRecentTokenQueryIds", value.joinToString(",")) }
        }

    // Provider suspensions as JSON, cached so a cold launch keeps honouring them until the next
    // sync. Null means never stored, which is what makes the manager sync regardless of the
    // interval.
    override var uSwapSuspensions: String?
        get() = preferences.getString(USWAP_SUSPENSIONS, null)
        set(value) {
            preferences.edit { putString(USWAP_SUSPENSIONS, value) }
        }

    override var uSwapExecutionTypes: String?
        get() = preferences.getString(USWAP_EXECUTION_TYPES, null)
        set(value) {
            preferences.edit { putString(USWAP_EXECUTION_TYPES, value) }
        }

    override var uSwapRouteScores: String?
        get() = preferences.getString(USWAP_ROUTE_SCORES, null)
        set(value) {
            preferences.edit { putString(USWAP_ROUTE_SCORES, value) }
        }

    override var uSwapSuspensionsSyncTime: Long
        get() = preferences.getLong(USWAP_SUSPENSIONS_SYNC_TIME, 0)
        set(value) {
            preferences.edit { putLong(USWAP_SUSPENSIONS_SYNC_TIME, value) }
        }

    // Confidential provider ids as JSON, cached so a cold launch keeps offering private send
    // until the next sync. Null means never stored, which is what makes the manager sync
    // regardless of the interval.
    override var privateSendProviderIds: String?
        get() = preferences.getString(PRIVATE_SEND_PROVIDER_IDS, null)
        set(value) {
            preferences.edit { putString(PRIVATE_SEND_PROVIDER_IDS, value) }
        }

    override var privateSendProviderIdsSyncTime: Long
        get() = preferences.getLong(PRIVATE_SEND_PROVIDER_IDS_SYNC_TIME, 0)
        set(value) {
            preferences.edit { putLong(PRIVATE_SEND_PROVIDER_IDS_SYNC_TIME, value) }
        }

    override var zcashAccountIds: Set<String>
        get() = preferences.getStringSet("zcashAccountIds", setOf()) ?: setOf()
        set(value) {
            preferences.edit().putStringSet("zcashAccountIds", value).apply()
        }

    override var zcashMigrationTransactionIds: Set<String>
        get() = preferences.getStringSet("zcashMigrationTransactionIds", setOf()) ?: setOf()
        set(value) {
            preferences.edit().putStringSet("zcashMigrationTransactionIds", value).apply()
        }

    // Absent until a height was decided; 0 is a decision too (see ZcashNu8ActivationManager).
    override var zcashNu8ActivationHeight: Long?
        get() = if (preferences.contains("zcashNu8ActivationHeight")) {
            preferences.getLong("zcashNu8ActivationHeight", 0L)
        } else {
            null
        }
        set(value) {
            value?.let {
                preferences.edit().putLong("zcashNu8ActivationHeight", it).apply()
            } ?: preferences.edit().remove("zcashNu8ActivationHeight").apply()
        }

    override var baseCurrencyCode: String?
        get() = preferences.getString(BASE_CURRENCY_CODE, null)
        set(value) {
            preferences.edit().putString(BASE_CURRENCY_CODE, value).apply()
        }

    override var authToken: String?
        get() = preferences.getString(AUTH_TOKEN, null)
        set(value) {
            preferences.edit().putString(AUTH_TOKEN, value).apply()
        }

    override val appId: String?
        get() {
            return when (val id = preferences.getString(APP_ID, null)) {
                null -> {
                    val newId = UUID.randomUUID().toString()
                    preferences.edit().putString(APP_ID, newId).apply()
                    newId
                }
                else -> id
            }
        }

    override var baseBitcoinProvider: String?
        get() = preferences.getString(BASE_BITCOIN_PROVIDER, null)
        set(value) {
            preferences.edit().putString(BASE_BITCOIN_PROVIDER, value).apply()
        }

    override var baseLitecoinProvider: String?
        get() = preferences.getString(BASE_LITECOIN_PROVIDER, null)
        set(value) {
            preferences.edit().putString(BASE_LITECOIN_PROVIDER, value).apply()
        }

    override var baseEthereumProvider: String?
        get() = preferences.getString(BASE_ETHEREUM_PROVIDER, null)
        set(value) {
            preferences.edit().putString(BASE_ETHEREUM_PROVIDER, value).apply()
        }

    override var baseDashProvider: String?
        get() = preferences.getString(BASE_DASH_PROVIDER, null)
        set(value) {
            preferences.edit().putString(BASE_DASH_PROVIDER, value).apply()
        }

    override var baseZcashProvider: String?
        get() = preferences.getString(BASE_ZCASH_PROVIDER, null)
        set(value) {
            preferences.edit().putString(BASE_ZCASH_PROVIDER, value).apply()
        }

    override var sortType: BalanceSortType
        get() {
            val sortString = preferences.getString(SORT_TYPE, null)
                ?: BalanceSortType.Value.getAsString()
            return BalanceSortType.getTypeFromString(sortString)
        }
        set(sortType) {
            preferences.edit().putString(SORT_TYPE, sortType.getAsString()).apply()
        }

    override var appVersions: List<AppVersion>
        get() {
            val versionsString = preferences.getString(APP_VERSIONS, null) ?: return listOf()
            val type = object : TypeToken<ArrayList<AppVersion>>() {}.type
            return gson.fromJson(versionsString, type)
        }
        set(value) {
            val versionsString = gson.toJson(value)
            preferences.edit().putString(APP_VERSIONS, versionsString).apply()
        }

    override var selectedPeriods: List<HsTimePeriod>
        get() {
            val jsonStr = preferences.getString("selectedPeriods", null) ?: return listOf()
            val type = object : TypeToken<ArrayList<HsTimePeriod>>() {}.type
            return gson.fromJson(jsonStr, type)
        }
        set(value) {
            val jsonStr = gson.toJson(value)
            preferences.edit().putString("selectedPeriods", jsonStr).apply()
        }

    override var roiPerformanceCoins: List<PerformanceCoin>
        get() {
            val jsonStr = preferences.getString("roiPerformanceCoins", null) ?: return listOf()
            val type = object : TypeToken<ArrayList<PerformanceCoin>>() {}.type
            return gson.fromJson(jsonStr, type)
        }
        set(value) {
            val jsonStr = gson.toJson(value)
            preferences.edit().putString("roiPerformanceCoins", jsonStr).apply()
        }

    override var isAlertNotificationOn: Boolean
        get() = preferences.getBoolean(ALERT_NOTIFICATION_ENABLED, true)
        set(enabled) {
            preferences.edit().putBoolean(ALERT_NOTIFICATION_ENABLED, enabled).apply()
        }

    override var encryptedSampleText: String?
        get() = preferences.getString(ENCRYPTION_CHECKER_TEXT, null)
        set(encryptedText) {
            preferences.edit().putString(ENCRYPTION_CHECKER_TEXT, encryptedText).apply()
        }

    override fun clear() {
        preferences.edit().clear().apply()
    }

    override var currentTheme: ThemeType
        get() = preferences.getString(CURRENT_THEME, null)?.let { ThemeType.valueOf(it) }
            ?: ThemeType.System
        set(themeType) {
            preferences.edit().putString(CURRENT_THEME, themeType.value).apply()
        }

    override var balanceViewType: BalanceViewType?
        get() = preferences.getString("balanceViewType", null)?.let {
            try {
                BalanceViewType.valueOf(it)
            } catch (e: IllegalArgumentException) {
                null
            }
        }
        set(value) {
            if (value != null) {
                preferences.edit().putString("balanceViewType", value.name).apply()
            } else {
                preferences.edit().remove("balanceViewType").apply()
            }
        }

    //  IKeyboardStorage

    override var isThirdPartyKeyboardAllowed: Boolean
        get() = preferences.getBoolean(THIRD_KEYBOARD_WARNING_MSG, false)
        set(enabled) {
            preferences.edit().putBoolean(THIRD_KEYBOARD_WARNING_MSG, enabled).apply()
        }

    //  IPinStorage

    override var failedAttempts: Int?
        get() {
            val attempts = preferences.getInt(FAILED_ATTEMPTS, 0)
            return when (attempts) {
                0 -> null
                else -> attempts
            }
        }
        set(value) {
            value?.let {
                preferences.edit().putInt(FAILED_ATTEMPTS, it).apply()
            } ?: preferences.edit().remove(FAILED_ATTEMPTS).apply()
        }

    override var lockoutUptime: Long?
        get() {
            val timestamp = preferences.getLong(LOCKOUT_TIMESTAMP, 0L)
            return when (timestamp) {
                0L -> null
                else -> timestamp
            }
        }
        set(value) {
            value?.let {
                preferences.edit().putLong(LOCKOUT_TIMESTAMP, it).apply()
            } ?: preferences.edit().remove(LOCKOUT_TIMESTAMP).apply()
        }

    override var biometricAuthEnabled: Boolean
        get() = preferences.getBoolean(BIOMETRIC_ENABLED, false)
        set(value) {
            preferences.edit().putBoolean(BIOMETRIC_ENABLED, value).apply()
        }

    override var pin: String?
        get() = preferences.getString(PIN, null)
        set(value) {
            preferences.edit().putString(PIN, value).apply()
        }

    //used only in db migration
    override var syncMode: SyncMode?
        get() = preferences.getString(SYNC_MODE, null)?.let {
            try {
                SyncMode.valueOf(it)
            } catch (e: IllegalArgumentException) {
                null
            }
        }
        set(syncMode) {
            preferences.edit().putString(SYNC_MODE, syncMode?.value).apply()
        }

    //used only in db migration
    override var bitcoinDerivation: AccountType.Derivation?
        get() {
            val derivationString = preferences.getString(BITCOIN_DERIVATION, null)
            return derivationString?.let { AccountType.Derivation.valueOf(it) }
        }
        set(derivation) {
            preferences.edit().putString(BITCOIN_DERIVATION, derivation?.value).apply()
        }

    //  IChartTypeStorage

    override var torEnabled: Boolean
        get() = preferences.getBoolean(TOR_ENABLED, false)
        @SuppressLint("ApplySharedPref")
        set(enabled) {
            //keep using commit() for synchronous storing
            preferences.edit().putBoolean(TOR_ENABLED, enabled).commit()
        }

    override var appLaunchCount: Int
        get() = preferences.getInt(APP_LAUNCH_COUNT, 0)
        set(value) {
            preferences.edit().putInt(APP_LAUNCH_COUNT, value).apply()
        }

    override var rateAppLastRequestTime: Long
        get() = preferences.getLong(RATE_APP_LAST_REQ_TIME, 0)
        set(value) {
            preferences.edit().putLong(RATE_APP_LAST_REQ_TIME, value).apply()
        }

    override var balanceHidden: Boolean
        get() = preferences.getBoolean(BALANCE_HIDDEN, false)
        set(value) {
            preferences.edit().putBoolean(BALANCE_HIDDEN, value).apply()
        }

    override var balanceAutoHideEnabled: Boolean
        get() = preferences.getBoolean(BALANCE_AUTO_HIDE_ENABLED, false)
        set(value) {
            preferences.edit().putBoolean(BALANCE_AUTO_HIDE_ENABLED, value).commit()
        }

    override var balanceTotalCoinUid: String?
        get() = preferences.getString("balanceTotalCoinUid", null)
        set(value) {
            preferences.edit().putString("balanceTotalCoinUid", value).apply()
        }

    override var termsAccepted: Boolean
        get() = preferences.getBoolean(TERMS_AGREED, false)
        set(value) {
            preferences.edit().putBoolean(TERMS_AGREED, value).commit()
        }

    override var swapTermsAccepted: Boolean
        get() = preferences.getBoolean(SWAP_TERMS_AGREED, false)
        set(value) {
            preferences.edit().putBoolean(SWAP_TERMS_AGREED, value).commit()
        }

    override var simulateFailSwap: SimulateFailSwapMode
        get() = SimulateFailSwapMode.fromString(preferences.getString("simulate-failed-swap", null))
        set(value) {
            preferences.edit().putString("simulate-failed-swap", value.name).apply()
        }

    override var showSwapProviderName: Boolean
        get() = preferences.getBoolean("show-swap-provider-name", false)
        set(value) {
            preferences.edit { putBoolean("show-swap-provider-name", value) }
        }

    override var passkeyTermsAccepted: Boolean
        get() = preferences.getBoolean(PASSKEY_TERMS_ACCEPTED, false)
        set(value) {
            preferences.edit(commit = true) { putBoolean(PASSKEY_TERMS_ACCEPTED, value) }
        }

    override var checkedTerms: List<String>
        get() = preferences.getString(CHECKED_TERMS, null)?.split(",") ?: listOf()
        set(value) {
            preferences.edit().putString(CHECKED_TERMS, value.joinToString(",")).apply()
        }

    override var currentMarketTab: MarketModule.Tab?
        get() = preferences.getString(MARKET_CURRENT_TAB, null)?.let {
            MarketModule.Tab.fromString(it)
        }
        set(value) {
            preferences.edit().putString(MARKET_CURRENT_TAB, value?.name).apply()
        }

    override var mainShowedOnce: Boolean
        get() = preferences.getBoolean(MAIN_SHOWED_ONCE, false)
        set(value) {
            preferences.edit().putBoolean(MAIN_SHOWED_ONCE, value).apply()
            mainShowedOnceFlow.update { value }
        }

    override val mainShowedOnceFlow = MutableStateFlow(mainShowedOnce)

    override var notificationId: String?
        get() = preferences.getString(NOTIFICATION_ID, null)
        set(value) {
            preferences.edit().putString(NOTIFICATION_ID, value).apply()
        }

    override var notificationServerTime: Long
        get() = preferences.getLong(NOTIFICATION_SERVER_TIME, 0)
        set(value) {
            preferences.edit().putLong(NOTIFICATION_SERVER_TIME, value).apply()
        }

    override var changelogShownForAppVersion: String?
        get() = preferences.getString(CHANGELOG_SHOWN_FOR_APP_VERSION, null)
        set(value) {
            preferences.edit().putString(CHANGELOG_SHOWN_FOR_APP_VERSION, value).apply()
        }

    override var ignoreRootedDeviceWarning: Boolean
        get() = preferences.getBoolean(IGNORE_ROOTED_DEVICE_WARNING, false)
        set(value) {
            preferences.edit().putBoolean(IGNORE_ROOTED_DEVICE_WARNING, value).apply()
        }

    override var launchPage: LaunchPage?
        get() = preferences.getString(LAUNCH_PAGE, null)?.let {
            LaunchPage.fromString(it)
        }
        set(value) {
            preferences.edit().putString(LAUNCH_PAGE, value?.name).apply()
        }

    override var appIcon: AppIcon?
        get() = preferences.getString(APP_ICON, null)?.let {
            AppIcon.fromString(it)
        }
        set(value) {
            preferences.edit().putString(APP_ICON, value?.name).apply()
        }

    override var mainTab: MainModule.MainNavigation?
        get() = preferences.getString(MAIN_TAB, null)?.let {
            MainModule.MainNavigation.fromString(it)
        }
        set(value) {
            preferences.edit().putString(MAIN_TAB, value?.name).apply()
        }

    override fun moneroActiveAccount(accountId: String): Int =
        preferences.getInt("monero_active_account_$accountId", 0)

    override fun setMoneroActiveAccount(accountId: String, accountIndex: Int) {
        preferences.edit().putInt("monero_active_account_$accountId", accountIndex).apply()
    }

    override var marketFavoritesSorting: WatchlistSorting?
        get() = preferences.getString(MARKET_FAVORITES_SORTING, null)?.let {
            WatchlistSorting.valueOf(it)
        }
        set(value) {
            preferences.edit().putString(MARKET_FAVORITES_SORTING, value?.name).apply()
        }

    override var marketFavoritesShowSignals: Boolean
        get() = preferences.getBoolean(MARKET_FAVORITES_SHOW_SIGNALS, false)
        set(value) {
            preferences.edit().putBoolean(MARKET_FAVORITES_SHOW_SIGNALS, value).apply()
            coroutineScope.launch {
                _marketSignalsStateChangedFlow.emit(value)
            }
        }

    override var marketFavoritesManualSortingOrder: List<String>
        get() = preferences.getString(MARKET_FAVORITES_MANUAL_SORTING_ORDER, null)?.split(",") ?: listOf()
        set(value) {
            preferences.edit().putString(MARKET_FAVORITES_MANUAL_SORTING_ORDER, value.joinToString(",")).apply()
        }

    override var marketFavoritesPeriod: TimeDuration?
        get() = preferences.getString(MARKET_FAVORITES_TIME_DURATION, null)?.let {
            TimeDuration.entries.find { period -> period.name == it }
        }
        set(value) {
            preferences.edit().putString(MARKET_FAVORITES_TIME_DURATION, value?.name).apply()
        }

    override var relaunchBySettingChange: Boolean
        get() = preferences.getBoolean(RELAUNCH_BY_SETTING_CHANGE, false)
        set(value) {
            preferences.edit().putBoolean(RELAUNCH_BY_SETTING_CHANGE, value).commit()
        }

    override var marketsTabEnabled: Boolean
        get() = preferences.getBoolean(MARKETS_TAB_ENABLED, true)
        set(value) {
            preferences.edit().putBoolean(MARKETS_TAB_ENABLED, value).commit()
            _marketsTabEnabledFlow.update {
                value
            }
        }

    override var recentlySentEnabled: Boolean
        get() = preferences.getBoolean("recentlySentEnabled", false)
        set(value) {
            preferences.edit(commit = true) { putBoolean("recentlySentEnabled", value) }
        }

    override var balanceTabButtonsEnabled: Boolean
        get() = preferences.getBoolean("balanceTabButtonsEnabled", true)
        set(value) {
            preferences.edit().putBoolean("balanceTabButtonsEnabled", value).apply()
            balanceTabButtonsEnabledFlow.update { value }
        }

    override var chartButtonEnabled: Boolean
        get() = preferences.getBoolean("chartButtonEnabled", true)
        set(value) {
            preferences.edit { putBoolean("chartButtonEnabled", value) }
            chartButtonEnabledFlow.update { value }
        }

    override var amountRoundingEnabled: Boolean
        get() = preferences.getBoolean("amountRoundingEnabled", true)
        set(value) {
            preferences.edit().putBoolean("amountRoundingEnabled", value).apply()
            amountRoundingEnabledFlow.update { value }
        }

    override val balanceTabButtonsEnabledFlow = MutableStateFlow(balanceTabButtonsEnabled)
    override val chartButtonEnabledFlow = MutableStateFlow(chartButtonEnabled)
    override val amountRoundingEnabledFlow = MutableStateFlow(amountRoundingEnabled)

    override var personalSupportEnabled: Boolean
        get() = preferences.getBoolean(PERSONAL_SUPPORT_ENABLED, false)
        set(enabled) {
            preferences.edit().putBoolean(PERSONAL_SUPPORT_ENABLED, enabled).apply()
        }

    override var hideSuspiciousTransactions: Boolean
        get() = preferences.getBoolean(HIDE_SUSPICIOUS_TX, true)
        set(value) {
            preferences.edit().putBoolean(HIDE_SUSPICIOUS_TX, value).apply()
        }

    override var pinRandomized: Boolean
        get() = preferences.getBoolean(PIN_RANDOMIZED, false)
        set(value) {
            preferences.edit().putBoolean(PIN_RANDOMIZED, value).apply()
        }

    private val _marketsTabEnabledFlow = MutableStateFlow(marketsTabEnabled)
    override val marketsTabEnabledFlow = _marketsTabEnabledFlow.asStateFlow()

    override var autoLockInterval: AutoLockInterval
        get() = preferences.getString(APP_AUTO_LOCK_INTERVAL, null)?.let {
            AutoLockInterval.fromRaw(it)
        } ?: AutoLockInterval.AFTER_1_MIN
        set(value) {
            preferences.edit().putString(APP_AUTO_LOCK_INTERVAL, value.raw).apply()
        }

    override var recipientAddressCheckEnabled: Boolean
        get() = preferences.getBoolean("recipientAddressCheckEnabled", true)
        set(value) {
            preferences.edit().putBoolean("recipientAddressCheckEnabled", value).apply()
        }

    override var utxoExpertModeEnabled: Boolean
        get() = preferences.getBoolean(UTXO_EXPERT_MODE, false)
        set(value) {
            preferences.edit().putBoolean(UTXO_EXPERT_MODE, value).apply()
            _utxoExpertModeEnabledFlow.update {
                value
            }
        }

    override var rbfEnabled: Boolean
        get() = preferences.getBoolean(RBF_ENABLED, true)
        set(value) {
            preferences.edit().putBoolean(RBF_ENABLED, value).apply()
        }

    override var statsLastSyncTime: Long
        get() = preferences.getLong(STATS_SYNC_TIME, 0)
        set(value) {
            preferences.edit().putLong(STATS_SYNC_TIME, value).apply()
        }

    override var priceChangeInterval: PriceChangeInterval
        get() = preferences.getString(PRICE_CHANGE_INTERVAL, null)?.let {
            PriceChangeInterval.fromRaw(it)
        } ?: PriceChangeInterval.LAST_24H
        set(value) {
            preferences.edit().putString(PRICE_CHANGE_INTERVAL, value.raw).apply()

            priceChangeIntervalFlow.update { value }
        }

    override val priceChangeIntervalFlow = MutableStateFlow(priceChangeInterval)

    override var uiStatsEnabled: Boolean?
        get() = when {
            preferences.contains(UI_STATS_ENABLED) -> {
                preferences.getBoolean(UI_STATS_ENABLED, false)
            }
            else -> null
        }
        set(value) {
            val editor = preferences.edit()
            if (value == null) {
                editor.remove(UI_STATS_ENABLED).apply()
            } else {
                editor.putBoolean(UI_STATS_ENABLED, value).apply()
            }
        }

    override var donateUsLastShownDate: Long?
        get() {
            val timestamp = preferences.getLong("donate_us_last_shown_time", 0L)
            return when (timestamp) {
                0L -> null
                else -> timestamp
            }
        }
        set(value) {
            value?.let {
                preferences.edit().putLong("donate_us_last_shown_time", it).apply()
            }
        }

    override var lastMigrationVersion: Int?
        get() = if (preferences.contains(LAST_MIGRATION_VERSION)) preferences.getInt(LAST_MIGRATION_VERSION, 0) else null
        set(value) {
            value?.let {
                preferences.edit().putInt(LAST_MIGRATION_VERSION, it).apply()
            }
        }

    private val defaultEnabledPaidActions = setOf("ScamProtection", "SwapProtection", "Phishing")

    private val _enabledPaidActionsFlow = MutableStateFlow(
        preferences.getStringSet(ENABLED_PAID_ACTIONS, null) ?: defaultEnabledPaidActions
    )
    override val enabledPaidActionsFlow = _enabledPaidActionsFlow.asStateFlow()

    override var enabledPaidActions: Set<String>
        get() = preferences.getStringSet(ENABLED_PAID_ACTIONS, null) ?: defaultEnabledPaidActions
        set(value) {
            preferences.edit { putStringSet(ENABLED_PAID_ACTIONS, value) }
            _enabledPaidActionsFlow.update { value }
        }

    override fun migrateEnabledPaidActionsFromDisabled() {
        if (!preferences.contains("disabled_paid_actions")) return
        if (preferences.contains(ENABLED_PAID_ACTIONS)) return
        val disabled = preferences.getStringSet("disabled_paid_actions", emptySet()) ?: emptySet()
        val enabled = mutableSetOf<String>()
        if ("ScamProtection" !in disabled) enabled.add("ScamProtection")
        if ("SwapProtection" !in disabled) enabled.add("SwapProtection")
        if ("SecureSend" in disabled) {
            // User explicitly disabled Secure Send: all checkers OFF
        } else {
            // User explicitly enabled Secure Send: all checkers ON
            enabled.addAll(listOf(
                AddressCheckType.Phishing.name,
                AddressCheckType.Blacklist.name,
                AddressCheckType.Sanction.name,
            ))
        }
        enabledPaidActions = enabled
    }
}
