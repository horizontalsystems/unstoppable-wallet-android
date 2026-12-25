package io.horizontalsystems.walletkit.chain.zcash

import cash.z.ecc.android.sdk.internal.jni.RustBackend
import cash.z.ecc.android.sdk.model.ZcashNetwork
import io.horizontalsystems.walletkit.modules.send.address.AddressValidationError
import io.horizontalsystems.walletkit.modules.send.address.EnterAddressValidator
import io.horizontalsystems.walletkit.core.App
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.core.IAdapterManager
import io.horizontalsystems.walletkit.core.adapters.zcash.ISendZcashAdapter
import io.horizontalsystems.walletkit.core.adapters.zcash.ZcashAdapter.ZcashError
import io.horizontalsystems.walletkit.core.providers.Translator
import io.horizontalsystems.walletkit.entities.Address
import io.horizontalsystems.marketkit.models.Token

class ZcashAddressValidator(
    private val token: Token,
    private val adapterManager: IAdapterManager,
    // set only for a swap recipient
    private val allowOwnAddress: Boolean = false,
    // the selected swap route delivers only to transparent addresses (CEX providers);
    // shielded/unified recipients would be rejected at order creation
    private val transparentOnly: Boolean = false,
    // a swap provider pays the recipient, not this wallet: a swap's destination, and a
    // CrossPay recipient, which may not be the wallet's own address
    private val paidByProvider: Boolean = allowOwnAddress,
) : EnterAddressValidator {
    private val sendAdapter by lazy { adapterManager.getAdapterForToken<ISendZcashAdapter>(token) }

    override suspend fun validate(address: Address) {
        val adapter = sendAdapter
        if (adapter == null) {
            // no enabled ZEC wallet (external swap recipient) — validate with the rust
            // backend directly instead of the wallet's synchronizer
            if (!ZcashStaticAddressValidator.isValid(address.hex)) {
                throw AddressValidationError.InvalidAddress(
                    Translator.getString(R.string.Send_Address_Error_InvalidAddress)
                )
            }
        } else {
            try {
                adapter.validate(address.hex)
            } catch (e: ZcashError.SendToSelfNotAllowed) {
                // the adapter recognized the wallet's own (valid) address — a legitimate
                // recipient when allowed (swap delivery target)
                if (!allowOwnAddress) {
                    throw AddressValidationError.SendToSelfForbidden(
                        Translator.getString(R.string.Send_Error_SendToSelf, "ZEC")
                    )
                }
            } catch (e: ZcashError.SaplingDepositsClosed) {
                throw saplingDepositsClosed().apply { initCause(e) }
            }
        }

        val refusal = providerRecipientRefusal(
            address = address.hex,
            paidByProvider = paidByProvider,
            isSapling = ZcashStaticAddressValidator::isSapling,
            isPostQuantumOnly = ZcashStaticAddressValidator::isPostQuantumOnly,
        )
        when (refusal) {
            ProviderRecipientRefusal.SaplingDepositsClosed -> throw saplingDepositsClosed()
            ProviderRecipientRefusal.PostQuantumOnly -> throw AddressValidationError.InvalidAddress(
                Translator.getString(R.string.Send_Address_Error_InvalidAddress)
            )
            null -> Unit
        }

        if (transparentOnly && !ZcashStaticAddressValidator.isTransparent(address.hex)) {
            throw AddressValidationError.InvalidAddress(
                Translator.getString(R.string.Swap_RecipientAddress_TransparentZcashRequired)
            )
        }
    }
}

/** Why a provider cannot be asked to pay a recipient. */
internal enum class ProviderRecipientRefusal { SaplingDepositsClosed, PostQuantumOnly }

/**
 * Why [address] cannot be a recipient that a swap provider pays, or null. Asked for every such
 * recipient, whether or not it may be the wallet's own address: a swap's destination may, a
 * CrossPay recipient may not, and a provider pays both.
 *
 * A provider pays later and from its own funds, so a recipient that only the Sapling pool can
 * receive for is refused before NU8 closes that pool as well. Providers pay shielded or legacy
 * transparent receivers; none is known to pay a post-quantum one, and a payout that cannot be
 * made is a stuck order.
 */
internal suspend fun providerRecipientRefusal(
    address: String,
    paidByProvider: Boolean,
    isSapling: suspend (String) -> Boolean,
    isPostQuantumOnly: suspend (String) -> Boolean,
): ProviderRecipientRefusal? = when {
    !paidByProvider -> null
    isSapling(address) -> ProviderRecipientRefusal.SaplingDepositsClosed
    isPostQuantumOnly(address) -> ProviderRecipientRefusal.PostQuantumOnly
    else -> null
}

private fun saplingDepositsClosed() = AddressValidationError.InvalidAddress(
    Translator.getString(R.string.Send_Address_Error_ZcashSaplingDepositsClosed)
)

// Address validation via the SDK's rust backend without a synchronizer. The backend's
// address checks only forward (address, networkId) to JNI — the db/params paths are
// stored but never read — so a backend over dummy paths is safe and cheap. Memoized:
// RustBackend.new loads the native library once.
internal object ZcashStaticAddressValidator {
    private val mutex = Mutex()
    private var backend: RustBackend? = null

    private suspend fun backend(): RustBackend = mutex.withLock {
        backend ?: run {
            val dummyDir = File(App.instance.cacheDir, "zcash-address-check")
            RustBackend.new(
                fsBlockDbRoot = File(dummyDir, "fs"),
                dataDbFile = File(dummyDir, "data.db"),
                saplingSpendFile = File(dummyDir, "spend.params"),
                saplingOutputFile = File(dummyDir, "output.params"),
                zcashNetworkId = ZcashNetwork.Mainnet.id,
            ).also { backend = it }
        }
    }

    suspend fun isValid(address: String): Boolean = withContext(Dispatchers.IO) {
        val backend = backend()
        backend.isValidTransparentAddr(address) ||
            backend.isValidSaplingAddr(address) ||
            backend.isValidUnifiedAddr(address) ||
            backend.isValidTexAddr(address)
    }

    // For IAddressHandler, whose checks are synchronous. The checks are plain JNI calls; only
    // the first call blocks on loading the native library.
    fun isValidBlocking(address: String): Boolean = runBlocking { isValid(address) }

    /**
     * Whether [address] is a Sapling address. A unified address with a Sapling receiver and no
     * Orchard one is paid through Sapling as well, but the SDK cannot tell whether an Orchard
     * receiver is present; such an address is caught on its proposal when the wallet pays it
     * (saplingDepositsClosedFor) and not at all when a swap provider does.
     */
    suspend fun isSapling(address: String): Boolean = withContext(Dispatchers.IO) {
        backend().isValidSaplingAddr(address)
    }

    /** Whether [address] is a unified address whose only receiver is post-quantum. */
    suspend fun isPostQuantumOnly(address: String): Boolean = withContext(Dispatchers.IO) {
        backend().isTPQAddr(address)
    }

    // TEX counts as transparent, mirroring ZcashAdapter's AddressType.Tex mapping
    suspend fun isTransparent(address: String): Boolean = withContext(Dispatchers.IO) {
        val backend = backend()
        backend.isValidTransparentAddr(address) || backend.isValidTexAddr(address)
    }
}
