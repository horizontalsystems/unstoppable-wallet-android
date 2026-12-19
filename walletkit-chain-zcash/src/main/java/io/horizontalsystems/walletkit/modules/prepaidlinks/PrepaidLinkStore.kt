package io.horizontalsystems.walletkit.modules.prepaidlinks

import android.content.Context
import com.google.gson.Gson
import io.horizontalsystems.walletkit.IEncryptionManager
import io.horizontalsystems.walletkit.core.App
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** A prepaid link this wallet created. [link] holds the key that spends it. */
data class PrepaidLinkRecord(
    val id: String,
    val link: String,
    val address: String,
    val amount: String,
    val description: String?,
    val createdAt: Long,
    val state: PrepaidLinkState,
    val fundingTxId: String? = null,
    // The ZEC network fee of the funding transaction.
    val networkFee: String? = null,
    // The last chain check of the link's wallet; null until one has run. See PrepaidLinkChainCheck.
    val chainStatus: PrepaidLinkChainStatus? = null,
    val chainConfirmations: Int? = null,
    val chainBlockSeconds: Int? = null,
    // Whether the link's wallet has ever held funds: an empty wallet then means redeemed.
    val fundsSeen: Boolean = false,
    // Hex nullifiers of the link's notes, which a redeeming transaction publishes.
    val nullifiers: List<String>? = null,
    // The coin a CrossPay order pays the link with; null when it is paid with ZEC.
    val payCoinCode: String? = null,
    // When its payment left: the ZEC send, or the completion of the order paying it.
    val paidAt: Long? = null,
    // The running CrossPay order's status, and when its exchange expects it done, in epoch millis.
    val orderStatus: String? = null,
    val orderExpectedAt: Long? = null,
    // Hidden from the main list only: an archived link keeps its code and can still be redeemed.
    val archived: Boolean = false,
    // The wallet account that created it; a link shows only while its account is visible.
    val accountId: String? = null,
)

/**
 * A prepaid link this wallet redeemed, kept as a receipt. It holds no key: a redeemed link is empty,
 * and the link may be another wallet's.
 */
data class PrepaidLinkReceipt(
    val id: String,
    // ZEC received after the network fee; null when the SDK did not report it.
    val amount: String?,
    val description: String?,
    val redeemedAt: Long,
    // The Zcash name the funds were sent to; null when they went to the redeeming account.
    val toName: String?,
    val txIds: List<String>,
    // The wallet account that redeemed it, since receipts are kept for every account.
    val accountId: String?,
    val accountName: String?,
)

enum class PrepaidLinkState {
    // Saved before its funding was handed to the network, with no clear outcome yet.
    Sending,

    // The funding transaction is broadcast: the code can be shared.
    Funded,

    // The wallet reported the funding as not sent. The key is kept in case funds arrive anyway.
    NotSent,

    // Saved before its CrossPay screen opened, with no order placed for it yet.
    Created,

    // A CrossPay order pays it; the code is shared once the order completes.
    Paying,

    // Every order paying it ended without paying. A late deposit seen on chain still funds it.
    PaymentFailed,
}

/**
 * Created prepaid links, each encrypted with the app's key store key. A link is saved before its
 * funding is sent, so its key survives a crash between broadcasting and showing the code.
 */
class PrepaidLinkStore(
    context: Context,
    private val encryption: IEncryptionManager,
    // What the current PIN shows: a duress PIN shows fewer accounts, and their links only.
    private val visibility: () -> PrepaidLinkVisibility,
) {

    private val preferences = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
    private val gson = Gson()
    private val _version = MutableStateFlow(0)

    /** Changes on every write, so screens know to read the records again. */
    val version: StateFlow<Int> = _version.asStateFlow()

    @Synchronized
    fun save(record: PrepaidLinkRecord) {
        val encrypted = encryption.encrypt(gson.toJson(record))
        // commit, not apply: the record must be on disk before the caller broadcasts.
        check(preferences.edit().putString(KEY_PREFIX + record.id, encrypted).commit())
        _version.value++
    }

    @Synchronized
    fun get(id: String): PrepaidLinkRecord? = preferences.getString(KEY_PREFIX + id, null)?.let(::decode)

    @Synchronized
    fun all(): List<PrepaidLinkRecord> = preferences.all
        .filterKeys { it.startsWith(KEY_PREFIX) }
        .values
        .mapNotNull { (it as? String)?.let(::decode) }
        .sortedByDescending { it.createdAt }

    @Synchronized
    fun update(id: String, transform: (PrepaidLinkRecord) -> PrepaidLinkRecord) {
        get(id)?.let { save(transform(it)) }
    }

    @Synchronized
    fun saveReceipt(receipt: PrepaidLinkReceipt) {
        check(preferences.edit().putString(RECEIPT_PREFIX + receipt.id, encryption.encrypt(gson.toJson(receipt))).commit())
        _version.value++
    }

    @Synchronized
    fun receipts(): List<PrepaidLinkReceipt> = preferences.all
        .filterKeys { it.startsWith(RECEIPT_PREFIX) }
        .values
        .mapNotNull { (it as? String)?.let { value -> decode(value, PrepaidLinkReceipt::class.java) } }
        .sortedByDescending { it.redeemedAt }

    /**
     * Whether a saved link can't be decrypted, as after the key store was reset; its key is lost.
     * Only the main PIN is told, since such a link may belong to an account a duress PIN hides.
     */
    @Synchronized
    fun hasUnreadableLinks(): Boolean = visibility().mainPin && preferences.all
        .filterKeys { it.startsWith(KEY_PREFIX) }
        .values
        .any { (it as? String)?.let(::decode) == null }

    /** The links of the accounts the current PIN shows. */
    fun visibleLinks(): List<PrepaidLinkRecord> = visibility().let { v -> all().filter { v.shows(it.accountId) } }

    /** The receipts of the accounts the current PIN shows. */
    fun visibleReceipts(): List<PrepaidLinkReceipt> = visibility().let { v -> receipts().filter { v.shows(it.accountId) } }

    private fun decode(encrypted: String): PrepaidLinkRecord? = decode(encrypted, PrepaidLinkRecord::class.java)

    private fun <T> decode(encrypted: String, type: Class<T>): T? =
        runCatching { gson.fromJson(encryption.decrypt(encrypted), type) }.getOrNull()

    companion object {
        private const val PREFERENCES = "prepaid_links"
        private const val KEY_PREFIX = "link_"
        private const val RECEIPT_PREFIX = "receipt_"

        val instance by lazy {
            PrepaidLinkStore(App.instance, App.encryptionManager) {
                PrepaidLinkVisibility(App.accountManager.accounts.mapTo(HashSet()) { it.id }, App.userManager.getUserLevel() == 0)
            }
        }
    }
}

/**
 * The accounts the current PIN shows, and whether it is the main PIN (level 0). A link or receipt
 * saved without its account can't be placed, so only the main PIN shows it, never a duress PIN.
 */
data class PrepaidLinkVisibility(val accountIds: Set<String>, val mainPin: Boolean) {
    fun shows(accountId: String?): Boolean = if (accountId == null) mainPin else accountId in accountIds
}
