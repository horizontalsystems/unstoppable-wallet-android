package io.horizontalsystems.walletkit.modules.enteraddress

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import io.horizontalsystems.walletkit.core.App
import io.horizontalsystems.walletkit.core.ILocalStorage
import io.horizontalsystems.walletkit.core.ViewModelUiState
import io.horizontalsystems.walletkit.core.address.AddressCheckManager
import io.horizontalsystems.walletkit.core.address.AddressCheckResult
import io.horizontalsystems.walletkit.core.address.AddressCheckType
import io.horizontalsystems.walletkit.core.chain.ChainRegistry
import io.horizontalsystems.walletkit.core.factories.AddressValidatorFactory
import io.horizontalsystems.walletkit.core.isEvm
import io.horizontalsystems.walletkit.core.utils.AddressUriParser
import io.horizontalsystems.walletkit.entities.Account
import io.horizontalsystems.walletkit.entities.Address
import io.horizontalsystems.walletkit.entities.DataState
import io.horizontalsystems.walletkit.modules.address.AddressHandlerEns
import io.horizontalsystems.walletkit.modules.address.AddressHandlerUdn
import io.horizontalsystems.walletkit.modules.address.AddressParserChain
import io.horizontalsystems.walletkit.modules.address.EnsResolverHolder
import io.horizontalsystems.walletkit.modules.address.IAddressHandler
import io.horizontalsystems.walletkit.modules.contacts.ContactsRepository
import io.horizontalsystems.walletkit.modules.send.address.AddressExtractor
import io.horizontalsystems.walletkit.modules.send.address.EnterAddressValidator
import io.horizontalsystems.marketkit.models.BlockchainType
import io.horizontalsystems.marketkit.models.Token
import io.horizontalsystems.marketkit.models.TokenQuery
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

class EnterAddressViewModel(
    private val token: Token,
    addressUriParser: AddressUriParser,
    initialAddress: String?,
    private val contactsRepository: ContactsRepository,
    private val recentAddresses: List<String>,
    walletAddresses: suspend () -> List<SContact>,
    private val domainParser: AddressParserChain,
    private val addressValidator: EnterAddressValidator,
    private val addressCheckManager: AddressCheckManager,
    private val allowNull: Boolean,
    private val localStorage: ILocalStorage
) : ViewModelUiState<EnterAddressUiState>() {
    private var address: Address? = null
    private val canBeSendToAddress: Boolean
        get() = (allowNull || address != null) && !addressValidationInProgress &&
            addressValidationError == null && walletsLoaded
    private var contactNameAddresses = contactsRepository.getContactAddressesByBlockchain(token.blockchainType)
    private var wallets: List<SContact> = listOf()

    // The recipient is handed over with its owner, so it waits for the wallets to be known:
    // an address sent off earlier would lose its wallet's name for good.
    private var walletsLoaded = false
    private val walletsJob: Job
    private var addressValidationInProgress: Boolean = false
    private var addressValidationError: Throwable? = null
    private val availableCheckTypes = addressCheckManager.availableCheckTypes(token)
    private var checkResults: Map<AddressCheckType, AddressCheckData> = mapOf()
    private var value = ""
    private var inputState: DataState<Address>? = null
    private var parseAddressJob: Job? = null
    private var pickJob: Job? = null
    private var picked: PickedAddress? = null
    private val checkJobs: MutableMap<AddressCheckType, Job> = mutableMapOf()

    private val addressExtractor = AddressExtractor(token.blockchainType, addressUriParser)
    private val addressCheckEnabled: Boolean
        get() = AddressCheckType.entries.any { it.name in localStorage.enabledPaidActions }

    init {
        initialAddress?.let { onEnterAddress(it) }
        observeCheckSettings()
        observeContacts()
        // Deriving an address can compute a seed from the wallet's recovery phrase
        walletsJob = viewModelScope.launch(Dispatchers.IO) {
            try {
                wallets = walletAddresses()
            } finally {
                walletsLoaded = true
                emitState()
            }
        }
    }

    // A contact added from this screen's empty state has to show up on return
    private fun observeContacts() {
        viewModelScope.launch {
            contactsRepository.contactsFlow.drop(1).collect {
                contactNameAddresses = contactsRepository.getContactAddressesByBlockchain(token.blockchainType)
                emitState()
            }
        }
    }

    private fun cancelAllJobs() {
        parseAddressJob?.cancel()
        checkJobs.values.forEach { it.cancel() }
        checkJobs.clear()
    }

    private fun buildInitialCheckResults(): Map<AddressCheckType, AddressCheckData> =
        availableCheckTypes.associateWith { type ->
            if (isCheckEnabled(type)) AddressCheckData(inProgress = true, disabled = false)
            else AddressCheckData(inProgress = false, disabled = true)
        }

    private fun observeCheckSettings() {
        viewModelScope.launch {
            var previous = localStorage.enabledPaidActions
            localStorage.enabledPaidActionsFlow.drop(1).collect { enabledActions ->
                for (type in availableCheckTypes) {
                    val key = type.name
                    val wasEnabled = key in previous
                    val isEnabled = key in enabledActions
                    if (wasEnabled == isEnabled) continue
                    val currentAddress = address ?: continue
                    if (value.isEmpty() || addressValidationError != null) continue
                    if (!isEnabled) {
                        checkJobs[type]?.cancel()
                        checkResults += mapOf(type to AddressCheckData(inProgress = false, disabled = true))
                        inputState = if (checkResults.none { it.value.checkResult == AddressCheckResult.Detected })
                            DataState.Success(currentAddress)
                        else DataState.Error(Exception())
                        emitState()
                    } else {
                        checkResults += mapOf(type to AddressCheckData(inProgress = true, disabled = false))
                        addressValidationInProgress = true
                        emitState()
                        startCheckJob(type, currentAddress)
                    }
                }
                previous = enabledActions
            }
        }
    }

    private fun isCheckEnabled(type: AddressCheckType) = type.name in localStorage.enabledPaidActions

    private fun startCheckJob(type: AddressCheckType, address: Address) {
        checkJobs[type]?.cancel()
        checkJobs[type] = viewModelScope.launch(Dispatchers.Default) {
            val result = try {
                if (addressCheckManager.isClear(type, address, token)) AddressCheckResult.Clear
                else AddressCheckResult.Detected
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                AddressCheckResult.NotAvailable
            }
            checkResults += mapOf(type to AddressCheckData(inProgress = false, disabled = false, checkResult = result))
            tryFinalizeProcessing()
        }
    }

    private fun tryFinalizeProcessing() {
        if (!addressValidationInProgress) return
        if (checkResults.any { it.value.inProgress }) return
        addressValidationInProgress = false
        inputState = if (
            addressValidationError == null &&
            checkResults.none { it.value.checkResult == AddressCheckResult.Detected }
        ) DataState.Success(address!!)
        else DataState.Error(Exception())
        emitState()
    }

    override fun createState(): EnterAddressUiState {
        val contacts = contactNameAddresses.map { SContact(it.name, it.contactAddress.address) }
        return EnterAddressUiState(
            canBeSendToAddress = canBeSendToAddress,
            recents = recentSuggestions(recentAddresses, contacts, wallets),
            wallets = wallets,
            contacts = contacts,
            value = value,
            inputState = inputState,
            address = address,
            // Matched against the lists the suggestions are built from, so a picked suggestion and
            // a typed address resolve to the same owner.
            owner = address?.let { addressOwner(it.hex, contacts, wallets) },
            addressValidationInProgress = addressValidationInProgress,
            addressValidationError = addressValidationError,
            checkResults = checkResults,
            picked = picked,
        )
    }

    /**
     * Takes an address of the suggestions as the recipient right away. It is one the user
     * sent to before or saved, so it gets no phishing check and is not shown in the input
     * first. One the validator rejects is put into the input instead, where its error shows.
     */
    fun onPickAddress(value: String) {
        if (pickJob?.isActive == true || picked != null) return

        pickJob = viewModelScope.launch(Dispatchers.Default) {
            val address = Address(value)
            try {
                addressValidator.validate(address)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                ensureActive()
                enterAddress(value)
                return@launch
            }
            ensureActive()
            // The owner is looked up among the wallets, so they have to be loaded first
            walletsJob.join()
            val contacts = contactNameAddresses.map { SContact(it.name, it.contactAddress.address) }
            picked = PickedAddress(address, addressOwner(address.hex, contacts, wallets))
            emitState()
        }
    }

    fun onPickedAddressHandled() {
        picked = null
        emitState()
    }

    fun onEnterAddress(value: String) {
        // What the user enters replaces a suggestion that is still on its way
        pickJob?.cancel()
        enterAddress(value)
    }

    private fun enterAddress(value: String) {
        cancelAllJobs()

        // An invalid input stays marked invalid until the new text is validated. Cleared
        // here, the error would drop out and come back on every character typed.
        val keepError = value.isNotBlank() && isInvalid(inputState, checkResults)

        address = null
        addressValidationInProgress = true
        checkResults = mapOf()
        if (!keepError) {
            inputState = null
            addressValidationError = null
        }

        if (value.isBlank()) {
            this.value = ""
            addressValidationInProgress = false
            emitState()
        } else {
            try {
                val addressString = addressExtractor.extractAddressFromUri(value.trim())
                this.value = addressString
                checkResults = buildInitialCheckResults()
                emitState()

                processAddress(addressString)
            } catch (e: Throwable) {
                addressValidationError = null
                inputState = DataState.Error(e)
                emitState()
            }
        }
    }

    private fun processAddress(addressText: String) {
        parseAddressJob = viewModelScope.launch(Dispatchers.Default) {
            try {
                val address = validateAddress(addressText) ?: return@launch
                dispatchChecks(address)
            } catch (_: CancellationException) {
            } catch (e: Throwable) {
                ensureActive()
                addressValidationError = null
                inputState = DataState.Error(e)
                emitState()
            }
        }
    }

    private suspend fun validateAddress(addressText: String): Address? {
        val address = domainParser.supportedHandler(addressText)
            ?.parseAddress(addressText) ?: Address(addressText)
        return try {
            addressValidator.validate(address)
            currentCoroutineContext().ensureActive()
            this.address = address
            addressValidationError = null
            inputState = null
            emitState()
            address
        } catch (_: CancellationException) {
            throw CancellationException()
        } catch (e: Throwable) {
            currentCoroutineContext().ensureActive()
            this.address = null
            addressValidationInProgress = false
            addressValidationError = e
            checkResults = mapOf()
            inputState = DataState.Error(Exception())
            emitState()
            null
        }
    }

    private fun dispatchChecks(address: Address) {
        // Checks toggled while the address was resolving are not seen by observeCheckSettings,
        // so the results are rebuilt from the current settings before any check starts.
        checkResults = buildInitialCheckResults()
        if (!addressCheckEnabled) {
            addressValidationInProgress = false
            inputState = DataState.Success(address)
            emitState()
            return
        }
        emitState()
        for (type in availableCheckTypes) {
            if (isCheckEnabled(type)) startCheckJob(type, address)
        }
        tryFinalizeProcessing()
    }

    class Factory(
        private val token: Token,
        private val address: String?,
        private val allowNull: Boolean,
        private val allowOwnAddress: Boolean = false,
        private val zcashTransparentOnly: Boolean = false,
        private val paidByProvider: Boolean = allowOwnAddress,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            val blockchainType = token.blockchainType
            val coinCode = token.coin.code
            val tokenQuery = TokenQuery(blockchainType, token.type)
            val ensHandler = AddressHandlerEns(blockchainType, EnsResolverHolder.resolver)
            val udnHandler =
                AddressHandlerUdn(tokenQuery, coinCode, App.appConfigProvider.udnApiKey)
            // Chain-specific name services go first: they reject foreign input without a network
            // call, whereas ENS and UDN attempt a remote lookup for any dotted name.
            val domainHandlers = mutableListOf<IAddressHandler>()
            domainHandlers.addAll(ChainRegistry[blockchainType]?.domainAddressHandlers().orEmpty())
            domainHandlers.add(ensHandler)
            domainHandlers.add(udnHandler)
            val addressParserChain = AddressParserChain(domainHandlers = domainHandlers)
            val addressUriParser = AddressUriParser(token.blockchainType, token.type)
            val addressValidator = AddressValidatorFactory.get(token, allowOwnAddress, zcashTransparentOnly, paidByProvider)
            val addressCheckManager = AddressCheckManager(App.spamManager)
            return EnterAddressViewModel(
                token,
                addressUriParser,
                address,
                App.contactsRepository,
                // Read before the first frame: the screen opens on Recents when there are any,
                // and a list arriving later would show Contacts first.
                if (App.localStorage.recentlySentEnabled) {
                    App.recentAddressManager.getRecentAddresses(blockchainType)
                } else {
                    listOf()
                },
                {
                    val plugin = ChainRegistry[blockchainType]
                    otherWalletAddresses(App.accountManager.accounts, App.accountManager.activeAccount?.id) {
                        // A recipient limited to transparent Zcash addresses cannot take the
                        // unified one a plain send is offered.
                        if (zcashTransparentOnly) {
                            plugin?.swapDestinationAddress(it, token)
                        } else {
                            plugin?.ownWalletAddress(it, token)
                        }
                    }
                },
                addressParserChain,
                addressValidator,
                addressCheckManager,
                allowNull,
                App.localStorage
            ) as T
        }
    }
}

data class EnterAddressUiState(
    val canBeSendToAddress: Boolean,
    /** The addresses last sent to on the token's blockchain, newest first; empty when switched off. */
    val recents: List<RecentSuggestion>,
    /** The user's other wallets with their address on the token's blockchain. */
    val wallets: List<SContact>,
    val contacts: List<SContact>,
    val value: String,
    val inputState: DataState<Address>?,
    val address: Address?,
    /** The contact or other wallet [address] belongs to, if any. */
    val owner: AddressOwner?,
    val addressValidationInProgress: Boolean,
    val addressValidationError: Throwable?,
    val checkResults: Map<AddressCheckType, AddressCheckData>,
    /** An address taken from the suggestions, to hand over as the recipient; null once handled. */
    val picked: PickedAddress? = null,
) {
    val risky = checkResults.any { result -> result.value.checkResult == AddressCheckResult.Detected }

    val phishingCheck = phishingCheck(address, checkResults)
}

/**
 * The Phishing Check of the entered [address], or null when there is nothing to say about
 * it: no valid address yet, a blockchain the check does not cover, or the check switched off.
 */
internal fun phishingCheck(
    address: Address?,
    checkResults: Map<AddressCheckType, AddressCheckData>,
): AddressCheckData? = checkResults[AddressCheckType.Phishing]
    ?.takeIf { address != null && !it.disabled }

data class PickedAddress(val address: Address, val owner: AddressOwner?)

/**
 * Whether the input is marked invalid: an error that is not a check's finding. An address a
 * check flagged is a valid one, and its error state says only that it is risky.
 */
internal fun isInvalid(
    inputState: DataState<Address>?,
    checkResults: Map<AddressCheckType, AddressCheckData>,
): Boolean = inputState is DataState.Error &&
    checkResults.none { it.value.checkResult == AddressCheckResult.Detected }

data class AddressCheckData(
    val inProgress: Boolean,
    val disabled: Boolean,
    val checkResult: AddressCheckResult = AddressCheckResult.NotAvailable
)

/**
 * The address of every account but the active one, for the Wallets tab. An account
 * whose address [addressOf] cannot derive (a type the blockchain does not support) is
 * left out. The order is that of Manage Wallets (`ManageAccountsViewModel`): the wallets
 * with keys by name, then the watch wallets by name.
 */
internal suspend fun otherWalletAddresses(
    accounts: List<Account>,
    activeAccountId: String?,
    addressOf: suspend (Account) -> String?,
): List<SContact> = accounts
    .filter { it.id != activeAccountId }
    .sortedBy { it.name.lowercase() }
    .sortedBy { it.isWatchAccount }
    .mapNotNull { account ->
        val address = try {
            addressOf(account)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        address?.let { SContact(account.name, it) }
    }
