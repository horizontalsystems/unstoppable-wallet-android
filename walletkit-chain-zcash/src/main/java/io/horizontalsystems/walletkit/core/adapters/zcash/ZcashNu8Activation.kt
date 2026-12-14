package io.horizontalsystems.walletkit.core.adapters.zcash

import android.content.Context
import cash.z.ecc.android.sdk.internal.jni.RustBackend
import cash.z.ecc.android.sdk.model.ZcashNetwork
import cash.z.ecc.android.sdk.type.AddressType
import co.electriccoin.lightwallet.client.LightWalletClient
import co.electriccoin.lightwallet.client.model.LightWalletEndpoint
import co.electriccoin.lightwallet.client.model.Response
import io.horizontalsystems.walletkit.core.App
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

// NU8 bridge. The Zcash SDK build the wallet ships has no mainnet NU8 activation height
// compiled in, so the wallet supplies it at runtime: the height ZIP 280 assigns, corrected by
// what two lightwalletd servers of different operators report when they agree. NU8 differs
// from NU7 for this wallet only in the consensus branch id its transactions are signed for,
// so a height that is somewhat late costs nothing once the chain is past it. The whole file
// goes away with the first SDK that carries the height itself.

/** One lightwalletd answer, reduced to what the policy reads. */
internal data class ZcashNu8Sample(
    val host: String,
    val chainName: String,
    val tip: Long,
    val branchId: Long?,
    val upgradeName: String,
    // An unsigned 64-bit protobuf field: Kotlin reads its upper half as negative numbers.
    val upgradeHeight: Long,
)

internal sealed interface ZcashNu8Decision {
    data object Keep : ZcashNu8Decision
    data class Store(val height: Long) : ZcashNu8Decision
    data object Clear : ZcashNu8Decision
}

internal object ZcashNu8Policy {
    const val NU8_BRANCH_ID = 0x42e13092L

    // Two operators: one server on a pre-release build with a tentative height cannot set it alone.
    val MAINNET_HOSTS = listOf("zec.rocks", "us.zec.stardust.rest")

    private const val MAX_HEIGHT = 0xFFFF_FFFFL

    /**
     * What the answers of [hosts] say about the NU8 activation height, given the [stored] one.
     * Every host must answer for [chainName], or nothing changes.
     */
    fun decide(
        samples: List<ZcashNu8Sample>,
        hosts: List<String>,
        chainName: String,
        stored: Long?,
        localBranchAt: (Long) -> Long?,
    ): ZcashNu8Decision {
        val answers = hosts.mapNotNull { host ->
            samples.firstOrNull { it.host == host && it.chainName == chainName }
        }
        if (answers.isEmpty() || answers.size != hosts.size) return ZcashNu8Decision.Keep

        val tip = answers.minOf { it.tip }
        val announced = announcedHeight(answers, tip)
        return when {
            // Before activation. Once NU8 is active the fields announce the upgrade after it:
            // a host that already serves NU8, or a stored height the chain has passed, rules
            // the announcement out.
            announced != null && answers.none { it.branchId == NU8_BRANCH_ID } &&
                (stored ?: Long.MAX_VALUE) > tip ->
                if (announced == stored) ZcashNu8Decision.Keep else ZcashNu8Decision.Store(announced)

            // After activation the fields are empty and every host serves NU8 at its tip. The
            // lower tip may be later than the real activation block; it is a height to sign
            // from, never one to rewind to.
            answers.all { it.branchId == NU8_BRANCH_ID } && localBranchAt(tip) != NU8_BRANCH_ID ->
                ZcashNu8Decision.Store(tip)

            // A stored height every host has passed without switching to NU8 was wrong.
            stored != null && stored <= tip && answers.all { it.isOnAnotherBranch() } ->
                ZcashNu8Decision.Clear

            else -> ZcashNu8Decision.Keep
        }
    }

    /** The height of the pending upgrade every host names alike, or null without one. */
    private fun announcedHeight(answers: List<ZcashNu8Sample>, tip: Long): Long? {
        val first = answers.first()
        val agreed = answers.all {
            it.upgradeName == first.upgradeName && it.upgradeHeight == first.upgradeHeight
        }
        return first.upgradeHeight.takeIf {
            agreed && first.upgradeName.isNotEmpty() && it in (tip + 1) until MAX_HEIGHT
        }
    }

    private fun ZcashNu8Sample.isOnAnotherBranch() = branchId != null && branchId != NU8_BRANCH_ID
}

/** The process-wide NU8 activation height of mainnet in the SDK's Rust core. */
internal interface ZcashNu8Bridge {
    /** Loads the core. Everything else may be called only after it. */
    suspend fun prepare()

    /** False, changing nothing, for a height the core refuses. */
    fun set(height: Long): Boolean
    fun clear()

    /** The height compiled into the SDK, or null when the build has none. */
    fun compiledHeight(): Long?

    /** The consensus branch id the core signs for at [height]. */
    fun branchAt(height: Long): Long?
}

internal object ZcashRustNu8Bridge : ZcashNu8Bridge {
    private val NETWORK_ID = ZcashNetwork.Mainnet.id

    override suspend fun prepare() = RustBackend.loadLibrary()

    // 0 clears the override in the core, so it is never passed on as a height.
    override fun set(height: Long): Boolean = height > 0 && RustBackend.setNu8Height(NETWORK_ID, height)

    override fun clear() {
        RustBackend.setNu8Height(NETWORK_ID, 0L)
    }

    override fun compiledHeight(): Long? = RustBackend.nu8Height(NETWORK_ID, true).takeIf { it >= 0 }

    override fun branchAt(height: Long): Long? =
        RustBackend.nu8BranchForHeight(NETWORK_ID, height).takeIf { it >= 0 }
}

/**
 * Keeps the NU8 activation height in the Rust core: applies the known one before anything
 * builds a transaction, and corrects it from the two servers.
 *
 * [storedHeight] is null until a height was ever decided (the ZIP 280 height applies), 0 after
 * the servers showed a height to be wrong (none applies), and the decided height otherwise.
 */
internal class ZcashNu8ActivationManager(
    private val bridge: ZcashNu8Bridge,
    private val storedHeight: () -> Long?,
    private val storeHeight: (Long?) -> Unit,
    private val fetchSamples: suspend (List<String>) -> List<ZcashNu8Sample>,
    private val seedHeight: Long = MAINNET_HEIGHT_ZIP_280,
    private val log: (String) -> Unit = {},
) {
    private val mutex = Mutex()
    private var applied = false

    private fun knownHeight(): Long? = when (val stored = storedHeight()) {
        null -> seedHeight
        CLEARED -> null
        else -> stored
    }

    /** Puts the known height into the core. Cheap after the first call of the process. */
    suspend fun ensureApplied() = mutex.withLock {
        if (!applied) {
            bridge.prepare()
            applyLocked()
            applied = true
        }
    }

    private fun applyLocked() {
        // A height compiled into the SDK is the SDK's own answer: it beats anything stored.
        if (bridge.compiledHeight() != null) {
            bridge.clear()
            log("NU8 height comes from the SDK")
            return
        }
        val height = knownHeight()
        if (height != null && bridge.set(height)) {
            log("NU8 height $height applied, branch ${branchName(height - 1)} before it and ${branchName(height)} from it")
        } else {
            bridge.clear()
        }
    }

    private fun branchName(height: Long) = bridge.branchAt(height)?.toString(HEX) ?: "unknown"

    /** False once the SDK carries the height itself: the servers are not asked then. */
    suspend fun followsServers(): Boolean {
        ensureApplied()
        return bridge.compiledHeight() == null
    }

    /** Asks the two servers and applies what they agree on. True when the height changed. */
    suspend fun refresh(): Boolean {
        if (!followsServers()) return false

        val samples = fetchSamples(ZcashNu8Policy.MAINNET_HOSTS)
        return mutex.withLock {
            val decision = ZcashNu8Policy.decide(
                samples = samples,
                hosts = ZcashNu8Policy.MAINNET_HOSTS,
                chainName = MAINNET_CHAIN_NAME,
                stored = knownHeight(),
                localBranchAt = bridge::branchAt,
            )
            when (decision) {
                ZcashNu8Decision.Keep -> false

                is ZcashNu8Decision.Store -> {
                    // Stored only once the core took it, so a refused height is asked for again.
                    if (!bridge.set(decision.height)) return@withLock false
                    storeHeight(decision.height)
                    log("NU8 height ${decision.height} taken from the servers")
                    true
                }

                ZcashNu8Decision.Clear -> {
                    storeHeight(CLEARED)
                    bridge.clear()
                    log("NU8 height dropped: the servers passed it on NU7")
                    true
                }
            }
        }
    }

    /** Whether a transaction built after block [latestHeight] is signed for NU8. */
    suspend fun isActiveAfter(latestHeight: Long): Boolean {
        ensureApplied()
        return bridge.branchAt(latestHeight + 1) == ZcashNu8Policy.NU8_BRANCH_ID
    }

    companion object {
        // ZIP 280, "NU8 network constants".
        const val MAINNET_HEIGHT_ZIP_280 = 3_685_000L

        const val MAINNET_CHAIN_NAME = "main"

        private const val CLEARED = 0L
        private const val HEX = 16
    }
}

/** The app's one [ZcashNu8ActivationManager], and the requests it sends. */
internal object ZcashNu8Activation {
    private const val TAG = "ZcashNu8"
    private const val PORT = 443
    private val REQUEST_TIMEOUT = 5.seconds

    val manager: ZcashNu8ActivationManager by lazy {
        ZcashNu8ActivationManager(
            bridge = ZcashRustNu8Bridge,
            storedHeight = { App.localStorage.zcashNu8ActivationHeight },
            storeHeight = { App.localStorage.zcashNu8ActivationHeight = it },
            fetchSamples = { hosts -> fetchSamples(App.instance, hosts) },
            log = { Timber.tag(TAG).i(it) },
        )
    }

    private suspend fun fetchSamples(context: Context, hosts: List<String>): List<ZcashNu8Sample> {
        // A direct request must never leave while the wallet is on Tor; the ZIP 280 height
        // stays in force without the servers.
        if (App.localStorage.torEnabled) return emptyList()

        return withContext(Dispatchers.IO) {
            coroutineScope {
                hosts.map { host -> async { fetchSample(context, host) } }.awaitAll().filterNotNull()
            }
        }
    }

    private suspend fun fetchSample(context: Context, host: String): ZcashNu8Sample? {
        val client = runCatching {
            LightWalletClient.new(context, LightWalletEndpoint(host, PORT, true), singleRequestTimeout = REQUEST_TIMEOUT)
        }.getOrNull()

        return try {
            val response = client?.let { withTimeoutOrNull(REQUEST_TIMEOUT) { it.getServerInfo() } }
            (response as? Response.Success)?.result?.let { info ->
                sample(
                    host = host,
                    chainName = info.chainName,
                    tip = info.blockHeightUnsafe.value,
                    consensusBranchId = info.consensusBranchId,
                    upgradeName = info.upgradeName,
                    upgradeHeight = info.upgradeHeight,
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (expected: Exception) {
            Timber.tag(TAG).w(expected, "%s did not answer", host)
            null
        } finally {
            withContext(NonCancellable) { runCatching { client?.dispose() } }
        }
    }

    fun sample(
        host: String,
        chainName: String,
        tip: Long,
        consensusBranchId: String,
        upgradeName: String,
        upgradeHeight: Long,
    ) = ZcashNu8Sample(
        host = host,
        chainName = chainName,
        tip = tip,
        branchId = consensusBranchId.trim().removePrefix("0x").removePrefix("0X").toLongOrNull(16),
        upgradeName = upgradeName,
        upgradeHeight = upgradeHeight,
    )
}

/**
 * Asks the servers for the NU8 activation height for as long as the SDK has none of its own, so
 * a wallet left open across the activation switches branches without a restart. It does not
 * stop when the wallet passes the height it holds: that height is confirmed by nobody until
 * the servers answer, and a check they missed must still be able to correct it.
 */
internal suspend fun ZcashNu8ActivationManager.keepCurrent(interval: Duration = NU8_HEIGHT_CHECK_INTERVAL) {
    while (true) {
        try {
            if (!followsServers()) return
            refresh()
        } catch (e: CancellationException) {
            throw e
        } catch (expected: Exception) {
            Timber.w(expected, "Zcash NU8 height check failed")
        }
        delay(interval)
    }
}

private val NU8_HEIGHT_CHECK_INTERVAL = 10.minutes

/**
 * ZIP 219: from NU8 no new value may enter the Sapling pool. The wallet pays from Orchard,
 * Ironwood or transparent funds, so a recipient it can reach only through a Sapling receiver
 * would get a transaction no block accepts. Judged for the next block after [tip], the earliest
 * one a new transaction can be mined in; while the tip is unknown nothing is refused.
 */
internal suspend fun ZcashNu8ActivationManager.saplingDepositsClosedFor(
    recipient: AddressType,
    address: String,
    tip: Long?,
): Boolean {
    // A Unified Address with a Sapling receiver and no Orchard one is paid through Sapling
    // even when it has a transparent receiver too.
    val saplingOnly = when (recipient) {
        is AddressType.Shielded -> true
        AddressType.Unified -> RustBackend.isSaplingOnlyUnifiedAddress(address)
        else -> false
    }
    return saplingOnly && tip != null && isActiveAfter(tip)
}
