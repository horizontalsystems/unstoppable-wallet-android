package io.horizontalsystems.walletkit.modules.watchaddress

import androidx.lifecycle.viewModelScope
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.core.ViewModelUiState
import io.horizontalsystems.walletkit.core.providers.Translator
import io.horizontalsystems.walletkit.core.stats.StatEvent
import io.horizontalsystems.walletkit.core.stats.StatPage
import io.horizontalsystems.walletkit.core.stats.stat
import io.horizontalsystems.walletkit.core.stats.statAccountType
import io.horizontalsystems.walletkit.entities.AccountType
import io.horizontalsystems.walletkit.entities.Address
import io.horizontalsystems.walletkit.entities.BitcoinAddress
import io.horizontalsystems.walletkit.entities.DataState
import io.horizontalsystems.walletkit.entities.MoneroWatchAddress
import io.horizontalsystems.walletkit.entities.tokenType
import io.horizontalsystems.walletkit.modules.address.AddressParserChain
import io.horizontalsystems.hdwalletkit.HDExtendedKey
import io.horizontalsystems.marketkit.models.BlockchainType
import io.horizontalsystems.walletkit.core.chain.ChainRegistry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class WatchAddressViewModel(
    private val watchAddressService: WatchAddressService,
    private val addressParserChain: AddressParserChain
) : ViewModelUiState<WatchAddressUiState>() {

    private var accountCreated = false
    private var submitButtonType: SubmitButtonType = SubmitButtonType.Next(false)
    private var type = Type.Unsupported
    private var address: Address? = null
    private var viewKey: String? = null
    private var birthdayHeight: Long? = null
    private var xPubKey: String? = null
    private var zcashViewingKey: String? = null
    private var accountType: AccountType? = null
    private var accountNameEdited = false
    private var assignedAccountName: String? = null
    private var inputState: DataState<String>? = null
    private var viewKeyState: DataState<String>? = null
    private var parseAddressJob: Job? = null
    private var openBirthdayHeightScreen: Boolean = false

    val defaultAccountName = watchAddressService.nextWatchAccountName()
    var accountName: String = defaultAccountName
        get() = field.ifBlank { defaultAccountName }
        private set

    override fun createState() = WatchAddressUiState(
        accountCreated = accountCreated,
        submitButtonType = submitButtonType,
        accountType = accountType,
        accountName = accountName,
        assignedAccountName = assignedAccountName,
        inputState = inputState,
        addressType = type,
        viewKeyState = viewKeyState,
        openBirthdayHeightScreen = openBirthdayHeightScreen,
        birthdayBlockchainType = if (type == Type.ZcashViewingKey) BlockchainType.Zcash else BlockchainType.Monero
    )

    fun onEnterAccountName(v: String) {
        accountNameEdited = v.isNotBlank()
        accountName = v
        assignedAccountName = null
        emitState()
    }

    fun randomAccountName(): String = watchAddressService.generateRandomWatchAccountName()

    fun onEnterInput(v: String) {
        parseAddressJob?.cancel()
        address = null
        xPubKey = null
        zcashViewingKey = null
        type = Type.Unsupported
        viewKey = null
        birthdayHeight = null
        viewKeyState = null

        if (v.isBlank()) {
            inputState = null
            if (!accountNameEdited) {
                accountName = defaultAccountName
                assignedAccountName = defaultAccountName
            }
            syncSubmitButtonType()
            emitState()
        } else {
            inputState = DataState.Loading
            syncSubmitButtonType()
            emitState()

            val vTrimmed = v.trim()
            parseAddressJob = viewModelScope.launch(Dispatchers.IO) {
                val handler = addressParserChain.supportedHandler(vTrimmed)

                if (handler == null) {
                    val isZcashViewingKey = try {
                        ChainRegistry[BlockchainType.Zcash]?.isWatchViewingKey(vTrimmed) == true
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Throwable) {
                        false
                    }
                    ensureActive()
                    withContext(Dispatchers.Main) {
                        if (isZcashViewingKey) {
                            setZcashViewingKey(vTrimmed)
                        } else {
                            setXPubKey(vTrimmed)
                        }
                    }
                    return@launch
                } else {
                    try {
                        val parsedAddress = handler.parseAddress(vTrimmed)
                        ensureActive()
                        withContext(Dispatchers.Main) {
                            if (parsedAddress is MoneroWatchAddress) {
                                setAddress(parsedAddress)
                                onEnterViewKey(parsedAddress.viewKey)
                                parsedAddress.height?.let {
                                    birthdayHeight = it
                                }
                            } else {
                                setAddress(parsedAddress)
                            }
                        }
                    } catch (t: Throwable) {
                        ensureActive()
                        withContext(Dispatchers.Main) {
                            inputState = DataState.Error(t)
                            syncSubmitButtonType()
                            emitState()
                        }
                    }
                }
            }
        }
    }

    fun onEnterViewKey(key: String) {
        val address = address
        if (address == null) {
            inputState = DataState.Error(UnsupportedAddress)
            syncSubmitButtonType()
            emitState()
            return
        }

        if (key.trim().isEmpty()) {
            viewKey = null
            viewKeyState = null
            syncSubmitButtonType()
            emitState()
            return
        }

        viewKeyState = DataState.Loading
        emitState()

        try {
            ChainRegistry[BlockchainType.Monero]?.validateWatchViewKey(key, address.hex)
            viewKeyState = DataState.Success(key)
            viewKey = key
        } catch (ex: Exception) {
            viewKeyState = DataState.Error(ex)
        }

        syncSubmitButtonType()
        emitState()
    }


    fun onBirthdayHeightScreenOpened() {
        openBirthdayHeightScreen = false
        emitState()
    }

    fun onBirthdayHeightEntered(height: Long?) {
        birthdayHeight = height
        doWatch()
    }

    fun onBirthdayHeightCancelled() {
        // Do nothing, user cancelled
    }

    private fun setAddress(address: Address) {
        this.address = address
        type = addressType(address)

        if (!accountNameEdited) {
            // A NEAR named account is its own name, so the parser leaves domain empty for it.
            val name = address.domain ?: address.hex.takeIf { type == Type.NearAddress && it.contains('.') }
            name?.let {
                accountName = it
                assignedAccountName = it
            }
        }

        inputState = DataState.Success(address.domain ?: address.hex)

        syncSubmitButtonType()
        emitState()
    }

    private fun setZcashViewingKey(input: String) {
        zcashViewingKey = AccountType.ZcashViewingKey.normalized(input)
        type = Type.ZcashViewingKey
        inputState = DataState.Success(input)

        syncSubmitButtonType()
        emitState()
    }

    private fun setXPubKey(input: String) {
        xPubKey = try {
            val hdKey = HDExtendedKey(input)
            require(hdKey.isPublic) {
                throw HDExtendedKey.ParsingError.WrongVersion
            }

            inputState = DataState.Success(input)
            type = Type.XPubKey

            input
        } catch (t: Throwable) {
            inputState = DataState.Error(UnsupportedAddress)
            type = Type.Unsupported

            null
        }

        syncSubmitButtonType()
        emitState()
    }

    private fun addressType(address: Address) = when (address.blockchainType) {
        BlockchainType.Bitcoin,
        BlockchainType.BitcoinCash,
        BlockchainType.ECash,
        BlockchainType.Litecoin,
        BlockchainType.Dash -> Type.BitcoinAddress

        BlockchainType.Ethereum,
        BlockchainType.BinanceSmartChain,
        BlockchainType.Polygon,
        BlockchainType.Avalanche,
        BlockchainType.Optimism,
        BlockchainType.Base,
        BlockchainType.ZkSync,
        BlockchainType.RobinhoodChain,
        BlockchainType.Arc,
        BlockchainType.ArbitrumOne,
        BlockchainType.Gnosis,
        BlockchainType.Fantom -> Type.EvmAddress

        BlockchainType.Solana -> Type.SolanaAddress
        BlockchainType.Tron -> Type.TronAddress
        BlockchainType.Ton -> Type.TonAddress
        BlockchainType.Stellar -> Type.StellarAddress
        BlockchainType.Xrp -> Type.XrpAddress
        BlockchainType.Near -> Type.NearAddress
        BlockchainType.Thorchain -> Type.ThorchainAddress
        BlockchainType.Mayachain -> Type.MayachainAddress
        BlockchainType.Monero -> Type.MoneroAddress
        BlockchainType.Zcash,
        BlockchainType.Zano,
        is BlockchainType.Unsupported,
        null -> Type.Unsupported
    }

    fun blockchainSelectionOpened() {
        accountType = null

        emitState()
    }

    fun onClickNext() {
        accountType = getAccountType()

        emitState()
    }

    fun onClickWatch() {
        if ((type == Type.MoneroAddress || type == Type.ZcashViewingKey) && birthdayHeight == null) {
            openBirthdayHeightScreen = true
            emitState()
            return
        }
        doWatch()
    }

    private fun doWatch() {
        try {
            val accountType = getAccountType() ?: throw Exception()

            watchAddressService.watchAll(accountType, accountName)

            accountCreated = true
            emitState()

            stat(
                page = StatPage.WatchWallet,
                event = StatEvent.WatchWallet(accountType.statAccountType)
            )
        } catch (_: Exception) {

        }
    }

    private fun syncSubmitButtonType() {
        submitButtonType = when (type) {
            Type.EvmAddress -> SubmitButtonType.Next(address != null)
            Type.XPubKey -> SubmitButtonType.Next(xPubKey != null)
            Type.SolanaAddress -> SubmitButtonType.Watch(address != null)
            Type.TronAddress -> SubmitButtonType.Watch(address != null)
            Type.BitcoinAddress -> SubmitButtonType.Watch(address != null)
            Type.TonAddress -> SubmitButtonType.Watch(address != null)
            Type.StellarAddress -> SubmitButtonType.Watch(address != null)
            Type.XrpAddress -> SubmitButtonType.Watch(address != null)
            Type.NearAddress -> SubmitButtonType.Watch(address != null)
            Type.ThorchainAddress -> SubmitButtonType.Watch(address != null)
            Type.MayachainAddress -> SubmitButtonType.Watch(address != null)
            Type.MoneroAddress -> SubmitButtonType.Watch(address != null && viewKey != null)
            Type.ZcashViewingKey -> SubmitButtonType.Watch(zcashViewingKey != null)
            Type.Unsupported -> SubmitButtonType.Watch(false)
        }
    }

    private fun getAccountType() = when (type) {
        Type.EvmAddress -> address?.let { AccountType.EvmAddress(it.hex) }
        Type.SolanaAddress -> address?.let { AccountType.SolanaAddress(it.hex) }
        Type.TronAddress -> address?.let { AccountType.TronAddress(it.hex) }
        Type.XPubKey -> xPubKey?.let { AccountType.HdExtendedKey(it) }
        Type.BitcoinAddress -> address?.let {
            if (it is BitcoinAddress) {
                AccountType.BitcoinAddress(address = it.hex, blockchainType = it.blockchainType!!, tokenType = it.tokenType)
            } else {
                throw IllegalStateException("Unsupported address type")
            }
        }

        Type.TonAddress -> address?.let {
            AccountType.TonAddress(it.hex)
        }

        Type.StellarAddress -> address?.let {
            AccountType.StellarAddress(it.hex)
        }

        Type.XrpAddress -> address?.let {
            AccountType.XrpAddress(it.hex)
        }
        Type.NearAddress -> address?.let {
            AccountType.NearAddress(it.hex)
        }

        Type.ThorchainAddress -> address?.let {
            AccountType.ThorchainAddress(it.hex)
        }

        Type.MayachainAddress -> address?.let {
            AccountType.MayachainAddress(it.hex)
        }

        Type.MoneroAddress -> address?.let {
            AccountType.MoneroWatchAccount(it.hex, viewKey!!, birthdayHeight ?: 1)
        }

        Type.ZcashViewingKey -> zcashViewingKey?.let {
            val minHeight = ChainRegistry[BlockchainType.Zcash]?.minBirthdayHeight() ?: 0
            AccountType.ZcashViewingKey(it, maxOf(birthdayHeight ?: 0, minHeight))
        }

        Type.Unsupported -> throw IllegalStateException("Unsupported address type")
    }

    enum class Type {
        EvmAddress,
        TronAddress,
        SolanaAddress,
        XPubKey,
        BitcoinAddress,
        TonAddress,
        StellarAddress,
        XrpAddress,
        NearAddress,
        ThorchainAddress,
        MayachainAddress,
        MoneroAddress,
        ZcashViewingKey,
        Unsupported
    }
}

data class WatchAddressUiState(
    val accountCreated: Boolean,
    val submitButtonType: SubmitButtonType,
    val accountType: AccountType?,
    val accountName: String?,
    // The name the screen chose by itself, for the name field to show; null once the user edits it
    val assignedAccountName: String?,
    val inputState: DataState<String>?,
    val addressType: WatchAddressViewModel.Type,
    val viewKeyState: DataState<String>?,
    val openBirthdayHeightScreen: Boolean,
    val birthdayBlockchainType: BlockchainType
)

sealed class SubmitButtonType {
    data class Watch(val enabled: Boolean) : SubmitButtonType()
    data class Next(val enabled: Boolean) : SubmitButtonType()
}

object UnsupportedAddress : Exception(Translator.getString(R.string.Watch_Error_InvalidAddressFormat))
