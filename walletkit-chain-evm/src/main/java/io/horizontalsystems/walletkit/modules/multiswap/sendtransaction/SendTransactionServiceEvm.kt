package io.horizontalsystems.walletkit.modules.multiswap.sendtransaction

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import io.horizontalsystems.designkit.theme.ComposeAppTheme
import io.horizontalsystems.walletkit.core.managers.EvmKitManagerRegistry
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.core.App
import io.horizontalsystems.walletkit.core.toHexString
import io.horizontalsystems.walletkit.core.ethereum.CautionViewItem
import io.horizontalsystems.walletkit.core.ethereum.CautionViewItemFactory
import io.horizontalsystems.walletkit.core.ethereum.EvmCoinServiceFactory
import io.horizontalsystems.walletkit.core.managers.EvmKitManager
import io.horizontalsystems.walletkit.entities.DataState
import io.horizontalsystems.walletkit.modules.evmfee.Cautions
import io.horizontalsystems.walletkit.modules.evmfee.Eip1559FeeSettings
import io.horizontalsystems.walletkit.modules.evmfee.EvmCommonGasDataService
import io.horizontalsystems.walletkit.modules.evmfee.EvmFeeModule
import io.horizontalsystems.walletkit.modules.evmfee.EvmFeeService
import io.horizontalsystems.walletkit.modules.evmfee.IEvmGasPriceService
import io.horizontalsystems.walletkit.modules.evmfee.LegacyFeeSettings
import io.horizontalsystems.walletkit.modules.evmfee.NumberInputWithButtons
import io.horizontalsystems.walletkit.modules.evmfee.eip1559.Eip1559FeeSettingsViewModel
import io.horizontalsystems.walletkit.modules.evmfee.eip1559.Eip1559GasPriceService
import io.horizontalsystems.walletkit.modules.evmfee.legacy.LegacyFeeSettingsViewModel
import io.horizontalsystems.walletkit.modules.evmfee.legacy.LegacyGasPriceService
import io.horizontalsystems.walletkit.modules.multiswap.ui.DataField
import io.horizontalsystems.walletkit.modules.multiswap.ui.DataFieldNonce
import io.horizontalsystems.walletkit.modules.nav3.HSNavigation
import io.horizontalsystems.walletkit.modules.send.SendModule
import io.horizontalsystems.walletkit.modules.send.evm.settings.SendEvmNonceService
import io.horizontalsystems.walletkit.modules.send.evm.settings.SendEvmNonceViewModel
import io.horizontalsystems.walletkit.modules.send.evm.settings.SendEvmSettingsModule
import io.horizontalsystems.walletkit.modules.send.evm.settings.SendEvmSettingsService
import io.horizontalsystems.walletkit.modules.send.evm.settings.SendEvmSettingsViewModel
import io.horizontalsystems.walletkit.ui.compose.TranslatableString
import io.horizontalsystems.walletkit.ui.compose.components.MenuItem
import io.horizontalsystems.walletkit.ui.compose.components.VSpacer
import io.horizontalsystems.walletkit.uiv3.TestTags
import io.horizontalsystems.walletkit.uiv3.components.HSScaffold
import io.horizontalsystems.walletkit.uiv3.components.info.TextBlock
import io.horizontalsystems.ethereumkit.models.Address
import io.horizontalsystems.ethereumkit.core.LegacyGasPriceProvider
import io.horizontalsystems.ethereumkit.core.eip1559.Eip1559GasPriceProvider
import io.horizontalsystems.ethereumkit.decorations.TransactionDecoration
import io.horizontalsystems.ethereumkit.models.GasPrice
import io.horizontalsystems.ethereumkit.models.TransactionData
import io.horizontalsystems.marketkit.models.BlockchainType
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.math.BigDecimal

class SendTransactionServiceEvm(
    private val blockchainType: BlockchainType,
    initialGasPrice: GasPrice? = null,
    initialNonce: Long? = null,
    minGasPrice: GasPrice? = null,
) : AbstractSendTransactionService(true, true) {
    private val token by lazy { App.evmBlockchainManager.getBaseToken(blockchainType)!! }
    private val evmKitWrapper by lazy {
        val account =
            App.accountManager.activeAccount ?: throw IllegalArgumentException("No active account")
        EvmKitManagerRegistry.getEvmKitManager(blockchainType)
            .getEvmKitWrapper(account, blockchainType)
    }
    // Lazy so a service that never started has nothing to release; see clear(). It also lets
    // feePriority, set after construction, reach the gas price service.
    private val gasPriceServiceDelegate = lazy<IEvmGasPriceService> {
        val evmKit = evmKitWrapper.evmKit
        if (evmKit.chain.isEIP1559Supported) {
            val gasPriceProvider = Eip1559GasPriceProvider(evmKit)
            Eip1559GasPriceService(
                gasProvider = gasPriceProvider,
                refreshSignalFlow = emptyFlow(),
                minGasPrice = minGasPrice as? GasPrice.Eip1559,
                initialGasPrice = initialGasPrice as? GasPrice.Eip1559,
                feePriority = feePriority,
            )
        } else {
            val gasPriceProvider = LegacyGasPriceProvider(evmKit)
            LegacyGasPriceService(
                gasPriceProvider = gasPriceProvider,
                minRecommendedGasPrice = (minGasPrice as? GasPrice.Legacy)?.legacyGasPrice,
                initialGasPrice = (initialGasPrice as? GasPrice.Legacy)?.legacyGasPrice,
                feePriority = feePriority,
            )
        }
    }
    private val gasPriceService by gasPriceServiceDelegate
    private val feeServiceDelegate = lazy {
        val gasDataService = EvmCommonGasDataService.instance(
            evmKitWrapper.evmKit,
            evmKitWrapper.blockchainType
        )
        EvmFeeService(evmKitWrapper.evmKit, gasPriceService, gasDataService)
    }
    private val feeService by feeServiceDelegate
    private val coinServiceFactory by lazy {
        EvmCoinServiceFactory(
            token,
            App.marketKit,
            App.currencyManager,
            App.coinManager
        )
    }
    private val nonceService by lazy {
        SendEvmNonceService(evmKitWrapper.evmKit, initialNonce)
    }
    private val settingsService by lazy { SendEvmSettingsService(feeService, nonceService) }

    private val baseCoinService = coinServiceFactory.baseCoinService
    private val cautionViewItemFactory by lazy { CautionViewItemFactory(baseCoinService) }

    private val _sendTransactionSettingsFlow = MutableStateFlow(
        SendTransactionSettingsEvm(null, evmKitWrapper.evmKit.receiveAddress)
    )
    override val sendTransactionSettingsFlow = _sendTransactionSettingsFlow.asStateFlow()
    override val supportsMevProtection = evmKitWrapper.merkleTransactionAdapter != null

    private var transaction: SendEvmSettingsService.Transaction? = null
    private var feeAmountData: SendModule.AmountData? = null
    private var cautions: List<CautionViewItem> = listOf()
    private var sendable = false
    private var loading = true
    private var fields = listOf<DataField>()

    override fun createState() = SendTransactionServiceState(
        uuid = uuid,
        networkFee = feeAmountData,
        cautions = cautions,
        sendable = sendable,
        loading = loading,
        fields = fields,
    )

    // The fee and gas-price services poll on scopes of their own, which the scope handed to
    // start() does not cancel.
    override fun clear() {
        if (feeServiceDelegate.isInitialized()) feeService.clear()
        if (gasPriceServiceDelegate.isInitialized()) gasPriceService.clear()
    }

    override fun start(coroutineScope: CoroutineScope) {
        gasPriceService.start()
        feeService.start()

        coroutineScope.launch {
            gasPriceService.stateFlow.collect { gasPriceState ->
                _sendTransactionSettingsFlow.update {
                    SendTransactionSettingsEvm(
                        gasPriceState.dataOrNull,
                        evmKitWrapper.evmKit.receiveAddress
                    )
                }
            }
        }
        coroutineScope.launch {
            settingsService.start()
        }
        coroutineScope.launch(Dispatchers.Default) {
            nonceService.start()
        }
        coroutineScope.launch {
            settingsService.stateFlow.collect { transactionState ->
                handleTransactionState(transactionState)
            }
        }
        coroutineScope.launch {
            nonceService.stateFlow.collect { nonceState ->
                handleNonceState(nonceState)
            }
        }
    }

    private fun handleNonceState(nonceState: DataState<SendEvmNonceService.State>) {
        fields = emptyList()

        nonceState.dataOrNull?.let {
            if (!it.default || it.fixed) {
                fields = listOf(DataFieldNonce(it.nonce))
            }
        }

        emitState()
    }

    private fun handleTransactionState(transactionState: DataState<SendEvmSettingsService.Transaction>) {
        loading = transactionState.loading
        transaction = transactionState.dataOrNull
        feeAmountData = transaction?.let {
            baseCoinService.amountData(
                it.gasData.estimatedFee,
                it.gasData.isSurcharged
            )
        }
        cautions = listOf()
        sendable = false

        when (transactionState) {
            is DataState.Error -> {
                cautions = cautionViewItemFactory.cautionViewItems(
                    listOf(),
                    listOf(transactionState.error)
                )
            }

            is DataState.Success -> {
                cautions = cautionViewItemFactory.cautionViewItems(
                    transactionState.data.warnings,
                    transactionState.data.errors
                )
                sendable = transactionState.data.errors.isEmpty()
            }

            DataState.Loading -> {
            }
        }

        emitState()
    }

    override suspend fun setSendTransactionData(data: SendTransactionData) {
        check(data is SendTransactionData.Evm)

        feeService.setGasLimit(data.gasLimit)
        feeService.setTransactionData(data.transactionData.toKitTransactionData())
    }

    // The fee estimate lands through the settings service's collector, so this instance keeps
    // describing the previous transaction until then; a replaced deposit gets a fresh instance
    // that starts from the gas price on screen and a nonce the user fixed, if any.
    override fun fresh(): AbstractSendTransactionService {
        val nonce = nonceService.state.dataOrNull?.takeIf { !it.default || it.fixed }?.nonce
        return SendTransactionServiceEvm(
            blockchainType,
            initialGasPrice = gasPriceService.stateFlow.value.dataOrNull?.gasPrice,
            initialNonce = nonce,
        ).also { it.feePriority = feePriority }
    }

    suspend fun signTransaction(): EvmKitManager.SignedTx {
        val tx = transaction ?: throw Exception("Transaction not ready")
        if (tx.errors.isNotEmpty()) throw Exception("Transaction has errors")
        return evmKitWrapper.sign(
            tx.transactionData,
            tx.gasData.gasPrice,
            tx.gasData.gasLimit,
            tx.nonce,
        )
    }

    override suspend fun sendTransaction(mevProtectionEnabled: Boolean): SendTransactionResult.Evm {
        val transaction = transaction ?: throw Exception()
        if (transaction.errors.isNotEmpty()) throw Exception()

        val transactionData = transaction.transactionData
        val gasPrice = transaction.gasData.gasPrice
        val gasLimit = transaction.gasData.gasLimit
        val nonce = transaction.nonce

        val fullTransaction = evmKitWrapper
            .send(transactionData, gasPrice, gasLimit, nonce, mevProtectionEnabled)
        return SendTransactionResult.Evm(fullTransaction.transaction.hash.toHexString())
    }

    fun decorate(transactionData: TransactionData): TransactionDecoration? {
        return evmKitWrapper.evmKit.decorate(transactionData)
    }

    fun fixNonce(nonce: Long) {
        nonceService.fixNonce(nonce)
    }

    @Composable
    override fun GetNonceSettingsContent(navigation: HSNavigation) {
        val nonceViewModel = viewModel<SendEvmNonceViewModel>(initializer = {
            SendEvmNonceViewModel(nonceService)
        })
        val sendSettingsViewModel = viewModel<SendEvmSettingsViewModel>(
            factory = SendEvmSettingsModule.Factory(settingsService, baseCoinService)
        )
        SendEvmNonceSettingsScreen(
            viewModel = sendSettingsViewModel,
            nonceViewModel = nonceViewModel,
            navigation = navigation
        )
    }

    @Composable
    override fun GetSettingsContent(navigation: HSNavigation) {
        val feeSettingsViewModel = viewModel<ViewModel>(
            factory = EvmFeeModule.Factory(
                feeService,
                gasPriceService,
                baseCoinService
            )
        )
        val sendSettingsViewModel = viewModel<SendEvmSettingsViewModel>(
            factory = SendEvmSettingsModule.Factory(settingsService, baseCoinService)
        )
        SendEvmFeeSettingsScreen(
            viewModel = sendSettingsViewModel,
            feeSettingsViewModel = feeSettingsViewModel,
            navigation = navigation
        )
    }
}

@Composable
fun SendEvmFeeSettingsScreen(
    viewModel: SendEvmSettingsViewModel,
    feeSettingsViewModel: ViewModel,
    navigation: HSNavigation
) {
    HSScaffold(
        title = stringResource(R.string.SendEvmSettings_Title),
        onBack = navigation::removeLastOrNull,
        menuItems = listOf(
            MenuItem(
                title = TranslatableString.ResString(R.string.Button_Reset),
                enabled = !viewModel.isRecommendedSettingsSelected,
                onClick = { viewModel.onClickReset() },
                tint = ComposeAppTheme.colors.jacob
            )
        )
    ) {
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .fillMaxSize()
        ) {
            when (feeSettingsViewModel) {
                is LegacyFeeSettingsViewModel -> {
                    LegacyFeeSettings(feeSettingsViewModel, navigation)
                }

                is Eip1559FeeSettingsViewModel -> {
                    Eip1559FeeSettings(feeSettingsViewModel, navigation)
                }
            }

            Cautions(viewModel.cautions)

            VSpacer(32.dp)
        }
    }
}

@Composable
fun SendEvmNonceSettingsScreen(
    viewModel: SendEvmSettingsViewModel,
    nonceViewModel: SendEvmNonceViewModel,
    navigation: HSNavigation
) {
    HSScaffold(
        title = stringResource(R.string.SendEvmSettings_Nonce),
        onBack = navigation::removeLastOrNull,
        menuItems = listOf(
            MenuItem(
                title = TranslatableString.ResString(R.string.Button_Reset),
                enabled = !viewModel.isRecommendedSettingsSelected,
                onClick = { viewModel.onClickReset() },
                tint = ComposeAppTheme.colors.jacob
            )
        )
    ) {
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .fillMaxSize()
        ) {
            val nonceUiState = nonceViewModel.uiState
            TextBlock(
                text = stringResource(R.string.SendEvmSettings_Nonce_Info),
            )
            VSpacer(8.dp)
            val textColor = when {
                nonceUiState.errors.isNotEmpty() -> ComposeAppTheme.colors.lucian
                nonceUiState.warnings.isNotEmpty() -> ComposeAppTheme.colors.jacob
                else -> ComposeAppTheme.colors.leah
            }
            NumberInputWithButtons(
                value = nonceUiState.nonce?.toBigDecimal() ?: BigDecimal.ZERO,
                decimals = 0,
                textColor = textColor,
                onValueChange = {
                    nonceViewModel.onEnterNonce(it.toLong())
                },
                onClickIncrement = nonceViewModel::onIncrementNonce,
                onClickDecrement = nonceViewModel::onDecrementNonce,
                inputModifier = Modifier.testTag(TestTags.NONCE_INPUT),
                minusModifier = Modifier.testTag(TestTags.NONCE_MINUS),
                plusModifier = Modifier.testTag(TestTags.NONCE_PLUS)
            )

            Cautions(viewModel.cautions)

            VSpacer(32.dp)
        }
    }
}

fun TransactionData.toEvmTransactionData() = EvmTransactionData(
    to = to.eip55,
    value = value,
    input = input,
)

internal fun EvmTransactionData.toKitTransactionData() = TransactionData(
    to = Address(to),
    value = value,
    input = input,
)
