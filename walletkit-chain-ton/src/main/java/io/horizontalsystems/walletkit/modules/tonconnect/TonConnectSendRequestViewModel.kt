package io.horizontalsystems.walletkit.modules.tonconnect

import androidx.lifecycle.viewModelScope
import com.tonapps.blockchain.ton.TonNetwork
import com.tonapps.extensions.equalsAddress
import com.tonapps.wallet.data.core.entity.RawMessageEntity
import com.tonapps.wallet.data.core.entity.SendRequestEntity
import io.horizontalsystems.walletkit.chain.ton.TonChainPlugin
import io.horizontalsystems.walletkit.core.App
import io.horizontalsystems.walletkit.core.adapters.TonTransactionConverter
import io.horizontalsystems.walletkit.core.chain.ChainRegistry
import io.horizontalsystems.walletkit.core.IAccountManager
import io.horizontalsystems.walletkit.core.ViewModelUiState
import io.horizontalsystems.walletkit.core.adapters.TonTransactionRecord
import io.horizontalsystems.walletkit.core.adapters.isTonSendOutcomeUnknown
import io.horizontalsystems.walletkit.core.managers.TonConnectManager
import io.horizontalsystems.walletkit.core.managers.TonKitWrapper
import io.horizontalsystems.walletkit.core.meta
import io.horizontalsystems.walletkit.modules.transactions.TransactionSource
import io.horizontalsystems.marketkit.models.BlockchainType
import io.horizontalsystems.marketkit.models.TokenQuery
import io.horizontalsystems.marketkit.models.TokenType
import io.horizontalsystems.tonkit.models.Event
import io.horizontalsystems.tonkit.models.SignTransaction
import io.horizontalsystems.tonkit.signer.ISigner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber

class TonConnectSendRequestViewModel(
    private val signTransaction: SignTransaction?,
    private val accountManager: IAccountManager,
    private val tonConnectManager: TonConnectManager,
) : ViewModelUiState<TonConnectSendRequestUiState>() {

    private val sendRequestEntity = signTransaction?.request
    private var error: TonConnectSendRequestError? = null
    private val transactionSigner = tonConnectManager.transactionSigner
    private val tonConnectKit = tonConnectManager.kit
    private var tonTransactionRecord: TonTransactionRecord? = null

    private var signer: ISigner? = null
    private var tonKitWrapper: TonKitWrapper? = null
    private var tonEvent: Event? = null
    private var confirmation: TonConnectSendConfirmation? = null

    override fun createState() = TonConnectSendRequestUiState(
        tonTransactionRecord = tonTransactionRecord,
        error = error,
        confirmEnabled = sendRequestEntity != null && signer != null && confirmation == null,
        rejectEnabled = sendRequestEntity != null && confirmation == null,
        confirmation = confirmation,
    )

    init {
        viewModelScope.launch(Dispatchers.Default) {
            prepareEnv()
            emitState()
        }
    }

    private suspend fun prepareEnv() {
        if (sendRequestEntity == null) {
            error = TonConnectSendRequestError.EmptySendRequest()
            return
        }

        try{
            sendRequestEntity.network
        } catch (e: Exception) {
            error = TonConnectSendRequestError.InvalidData("Invalid network")
            responseBadRequest(sendRequestEntity)
            return
        }

        validateFromAddress(
            sendRequestEntity,
            signTransaction?.dApp?.accountId
        )?.let { validationError ->
            error = validationError
            responseBadRequest(sendRequestEntity)
            return
        }

        if (validUntilIsInvalid(sendRequestEntity)) {
            error = TonConnectSendRequestError.InvalidData("Invalid validUntil field")

            responseBadRequest(sendRequestEntity)
            return
        }

        if (requestExpired(sendRequestEntity)) {
            error = TonConnectSendRequestError.InvalidData("Field validUntil has expired")

            responseBadRequest(sendRequestEntity)
            return
        }

        try {
            val messages = sendRequestEntity.messages
            if (addressIsRaw(messages)) {
                error = TonConnectSendRequestError.InvalidData("Send to Raw address is not allowed")
                responseBadRequest(sendRequestEntity)
                return
            }
        } catch (e: Exception) {
            error = TonConnectSendRequestError.InvalidData("Failed to parse messages")
            responseBadRequest(sendRequestEntity)
            return
        }

        if (isTestnet(sendRequestEntity)) {
            error = TonConnectSendRequestError.InvalidData("Send to Testnet is not allowed")
            responseBadRequest(sendRequestEntity)
            return
        }

        if (sendRequestEntity.messages.isEmpty()) {
            error = TonConnectSendRequestError.InvalidData("Empty messages")
            responseBadRequest(sendRequestEntity)
            return
        }

        val (accountId, _) = sendRequestEntity.dAppId.split(":", limit = 2)
        val account = accountManager.account(accountId)

        if (account == null) {
            error = TonConnectSendRequestError.AccountNotFound()
            return
        } else if (account != accountManager.activeAccount) {
            error = TonConnectSendRequestError.DifferentAccount("Incorrect account selected")
            responseBadRequest(sendRequestEntity)
            return
        }

        val tonKitWrapper = (ChainRegistry[BlockchainType.Ton] as TonChainPlugin).kitManager.getNonActiveTonKitWrapper(account).also {
            tonKitWrapper = it
        }
        val signer = tonKitWrapper.signer().also {
            signer = it
        }

        val accountBalance = tonKitWrapper.tonKit.account?.balance
        if (accountBalance != null) {
            val totalSentAmount = sendRequestEntity.messages.sumOf { it.amount }
            if (totalSentAmount > accountBalance){
                error = TonConnectSendRequestError.InvalidData("Transaction amount exceeds available balance")
                responseBadRequest(sendRequestEntity)
                return
            }
        }

        val tonEvent = try {
            val event = transactionSigner.getDetails(sendRequestEntity, signer.publicKey)
            tonEvent = event
            event
        } catch (e: Exception) {
            error = TonConnectSendRequestError.InvalidData("Failed to get details")
            responseBadRequest(sendRequestEntity)
            return
        }

        val token = App.coinManager.getToken(TokenQuery(BlockchainType.Ton, TokenType.Native))
        if (token == null) {
            error = TonConnectSendRequestError.Other("Token Ton not found")
            return
        }

        val transactionSource = TransactionSource(token.blockchain, account, token.type.meta)

        val tonTransactionConverter = TonTransactionConverter(
            tonKitWrapper.tonKit.receiveAddress,
            App.coinManager,
            transactionSource,
            token
        )

        tonTransactionRecord = tonTransactionConverter?.createTransactionRecord(tonEvent)
    }

    /**
     * Validates that the 'from' address in the request matches the connected account address.
     * @return null if valid, or an error if invalid
     */
    private fun validateFromAddress(
        sendRequestEntity: SendRequestEntity,
        connectionAccountId: String?
    ): TonConnectSendRequestError? {
        val requestAccountId = try {
            sendRequestEntity.fromAccountId
        } catch (e: Exception) {
            return TonConnectSendRequestError.InvalidData("Invalid \"from\" address")
        }

        if (requestAccountId != null && connectionAccountId != null
            && !requestAccountId.equalsAddress(connectionAccountId)
        ) {
            return TonConnectSendRequestError.InvalidData(
                "Invalid \"from\" address. Specified wallet address not connected to this app."
            )
        }

        return null
    }

    private fun isTestnet(sendRequestEntity: SendRequestEntity): Boolean {
        return sendRequestEntity.network == TonNetwork.TESTNET
    }

    private fun addressIsRaw(messages: List<RawMessageEntity>): Boolean {
        messages.forEach { message ->
            if (message.addressValue.contains(":", ignoreCase = true)) {
                return true
            }
        }
        return false
    }

    private suspend fun TonConnectSendRequestViewModel.responseBadRequest(entity: SendRequestEntity) {
        withContext(Dispatchers.IO) {
            tonConnectKit.badRequest(entity)
        }
    }

    private fun validUntilIsInvalid(sendRequestEntity: SendRequestEntity): Boolean {
        return try {
            sendRequestEntity.validUntil
            false
        } catch (e: IllegalArgumentException) {
            true
        }
    }

    private fun requestExpired(sendRequestEntity: SendRequestEntity): Boolean {
        return sendRequestEntity.validUntil < System.currentTimeMillis() / 1000
    }

    /** The outcome is kept in the state: the user may open another page and return before it is known. */
    fun confirm() {
        val sendRequestEntity = sendRequestEntity ?: return
        val signer = signer?.takeIf { confirmation == null } ?: return

        confirmation = TonConnectSendConfirmation.Sending
        emitState()

        // NonCancellable: closing the page after the broadcast would leave the dApp without an
        // answer, and it could ask to send again. The dispatcher is switched inside, not in
        // launch: a launch that waits for a thread can be cancelled before it gets here.
        viewModelScope.launch {
            confirmation = withContext(Dispatchers.Default + NonCancellable) {
                runCatching { signAndSend(sendRequestEntity, signer) }.fold(
                    onSuccess = { it },
                    onFailure = { TonConnectSendConfirmation.Failed(it) },
                )
            }
            emitState()
        }
    }

    /** Throws when nothing was sent. */
    private suspend fun signAndSend(
        sendRequestEntity: SendRequestEntity,
        signer: ISigner,
    ): TonConnectSendConfirmation {
        if (requestExpired(sendRequestEntity)) {
            try {
                responseBadRequest(sendRequestEntity)
            } catch (e: Exception) {
                Timber.e(e, "TonConnect expiry reply did not reach the dApp")
            }
            throw IllegalArgumentException("Field validUntil has expired")
        }

        val boc = transactionSigner.sign(sendRequestEntity, signer)

        val outcome = try {
            tonKitWrapper?.tonKit?.send(boc)
            TonConnectSendConfirmation.Sent
        } catch (e: Exception) {
            if (!isTonSendOutcomeUnknown(e)) throw e
            Timber.e(e, "TonConnect broadcast was not confirmed")
            TonConnectSendConfirmation.Unknown
        }

        // Also when the outcome is unknown: the dApp can look for the transaction it is given,
        // while one left without an answer could ask to send again
        try {
            tonConnectKit.approve(sendRequestEntity, boc)
        } catch (e: Exception) {
            // The transaction is sent: reported as a failure, it would be sent again
            Timber.e(e, "TonConnect approval did not reach the dApp")
        }

        return outcome
    }

    fun reject() {
        val sendRequestEntity = sendRequestEntity ?: return

        viewModelScope.launch(Dispatchers.Default) {
            tonConnectKit.reject(sendRequestEntity)
        }
    }
}

sealed class TonConnectSendRequestError : Error() {
    class InvalidData(override val message: String) : TonConnectSendRequestError()
    class EmptySendRequest : TonConnectSendRequestError()
    class AccountNotFound : TonConnectSendRequestError()
    class DifferentAccount(override val message: String) : TonConnectSendRequestError()
    class Other(override val message: String) : TonConnectSendRequestError()
}

sealed interface TonConnectSendConfirmation {
    data object Sending : TonConnectSendConfirmation
    data object Sent : TonConnectSendConfirmation

    /** The node did not confirm the transaction, but may have accepted it. */
    data object Unknown : TonConnectSendConfirmation
    data class Failed(val error: Throwable) : TonConnectSendConfirmation
}

data class TonConnectSendRequestUiState(
    val tonTransactionRecord: TonTransactionRecord?,
    val error: TonConnectSendRequestError?,
    val confirmEnabled: Boolean,
    val rejectEnabled: Boolean,
    val confirmation: TonConnectSendConfirmation?,
)
