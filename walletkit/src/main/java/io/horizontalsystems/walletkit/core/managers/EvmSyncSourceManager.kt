package io.horizontalsystems.walletkit.core.managers

import android.net.Uri
import io.horizontalsystems.walletkit.core.providers.HsApiKey
import io.horizontalsystems.walletkit.core.providers.IAppConfigProvider
import io.horizontalsystems.walletkit.core.storage.BlockchainSettingsStorage
import io.horizontalsystems.walletkit.core.storage.EvmSyncSourceStorage
import io.horizontalsystems.walletkit.entities.EvmSyncSource
import io.horizontalsystems.walletkit.entities.EvmSyncSourceRecord
import io.horizontalsystems.marketkit.models.BlockchainType
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import java.net.URI

class EvmSyncSourceManager(
    private val appConfigProvider: IAppConfigProvider,
    private val blockchainSettingsStorage: BlockchainSettingsStorage,
    private val evmSyncSourceStorage: EvmSyncSourceStorage,
) {

    // Each event names a different blockchain whose kit must restart, so a deep
    // buffer instead of conflation: dropping an event would skip that restart.
    // 64 matches the Channel.BUFFERED capacity the replaced Rx asFlow() bridge
    // used, so only the overflow behavior changed (drop oldest vs block, which
    // could ANR). tryEmit stays non-blocking; sources change one at a time in
    // practice, so overflow is unreachable.
    private val _syncSourceFlow = MutableSharedFlow<BlockchainType>(
        extraBufferCapacity = 64,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    val syncSourceFlow = _syncSourceFlow.asSharedFlow()

    private val _syncSourcesUpdatedFlow =
        MutableSharedFlow<BlockchainType>(replay = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val syncSourcesUpdatedFlow = _syncSourcesUpdatedFlow.asSharedFlow()

    /** Auto-Select between the built-in sources of a chain. */
    // Held for every write of a chain's selected source or Auto-Select setting, and for a
    // check that is followed by such a write: a pick by the user and a write made in the
    // background (the default derived on first use, the startup probe's winner) must not
    // come between each other's steps
    internal val selectionLock = Any()

    val autoSelect = EvmSyncSourceAutoSelect(this, blockchainSettingsStorage, evmSyncSourceStorage)

    fun defaultSyncSources(blockchainType: BlockchainType): List<EvmSyncSource> {
        return when (blockchainType) {
            BlockchainType.Ethereum -> listOf(
                evmSyncSource(
                    blockchainType,
                    "Unstoppable",
                    listOf(URI(appConfigProvider.blocksDecodedEthereumRpc))
                ),
                evmSyncSource(
                    blockchainType,
                    "Tenderly",
                    listOf(URI("https://gateway.tenderly.co/public/mainnet"))
                ),
                evmSyncSource(
                    blockchainType,
                    "PublicNode",
                    listOf(URI("https://ethereum-rpc.publicnode.com"))
                )
            )

            BlockchainType.BinanceSmartChain -> listOf(
                evmSyncSource(
                    blockchainType,
                    "Binance",
                    listOf(URI("https://bsc-dataseed.binance.org/"), URI("https://bsc-dataseed1.defibit.io/"), URI("https://bsc-dataseed1.ninicoin.io/"), URI("https://bsc-dataseed2.defibit.io/"), URI("https://bsc-dataseed3.defibit.io/"), URI("https://bsc-dataseed4.defibit.io/"), URI("https://bsc-dataseed2.ninicoin.io/"), URI("https://bsc-dataseed3.ninicoin.io/"), URI("https://bsc-dataseed4.ninicoin.io/"), URI("https://bsc-dataseed1.binance.org/"), URI("https://bsc-dataseed2.binance.org/"), URI("https://bsc-dataseed3.binance.org/"), URI("https://bsc-dataseed4.binance.org/"))
                ),
                evmSyncSource(
                    blockchainType,
                    "BlockRazor",
                    listOf(URI("https://unstoppable.bsc.blockrazor.xyz"))
                ),
                evmSyncSource(
                    blockchainType,
                    "48club",
                    listOf(URI("https://unstoppable.rpc.48.club"))
                ),
                evmSyncSource(
                    blockchainType,
                    "BSC RPC",
                    listOf(URI("https://bscrpc.com"))
                )
            )

            BlockchainType.Polygon -> listOf(
                evmSyncSource(
                    blockchainType,
                    "Polygon RPC",
                    listOf(URI("https://polygon.drpc.org"), URI("https://1rpc.io/matic"))
                ),
                evmSyncSource(
                    blockchainType,
                    "PublicNode",
                    listOf(URI("https://polygon-bor-rpc.publicnode.com"))
                )
            )

            BlockchainType.Avalanche -> listOf(
                evmSyncSource(
                    blockchainType,
                    "Avax Network",
                    listOf(URI("https://api.avax.network/ext/bc/C/rpc"))
                ),
                evmSyncSource(
                    blockchainType,
                    "PublicNode",
                    listOf(URI("https://avalanche-c-chain-rpc.publicnode.com"))
                )
            )

            BlockchainType.Optimism -> listOf(
                evmSyncSource(
                    blockchainType,
                    "Unstoppable",
                    listOf(URI("https://optimism-rpc.unstoppable.money"))
                ),
                evmSyncSource(
                    blockchainType,
                    "Optimism",
                    listOf(URI("https://mainnet.optimism.io"))
                ),
                evmSyncSource(
                    blockchainType,
                    "PublicNode",
                    listOf(URI("https://optimism-rpc.publicnode.com"))
                )
            )

            BlockchainType.Base -> listOf(
                evmSyncSource(
                    blockchainType,
                    "Unstoppable",
                    listOf(URI("https://base-rpc.unstoppable.money"))
                ),
                evmSyncSource(
                    blockchainType,
                    "PublicNode",
                    listOf(URI("https://base-rpc.publicnode.com"))
                ),
                evmSyncSource(
                    blockchainType,
                    "dRPC",
                    listOf(URI("https://base.drpc.org"))
                ),
                evmSyncSource(
                    blockchainType,
                    "Base",
                    listOf(URI("https://mainnet.base.org"))
                ),
            )

            BlockchainType.ZkSync -> listOf(
                evmSyncSource(
                    blockchainType,
                    "ZKsync",
                    listOf(URI("https://mainnet.era.zksync.io"))
                ),
                evmSyncSource(
                    blockchainType,
                    "dRPC",
                    listOf(URI("https://zksync.drpc.org"))
                )
            )

            BlockchainType.RobinhoodChain -> listOf(
                evmSyncSource(
                    blockchainType,
                    "Unstoppable",
                    listOf(URI("https://robinhood-rpc.unstoppable.money"))
                ),
                evmSyncSource(
                    blockchainType,
                    "Alchemy",
                    appConfigProvider.alchemyApiKey.map { URI("https://robinhood-mainnet.g.alchemy.com/v2/$it") },
                    displayUrl = "https://robinhood-mainnet.g.alchemy.com"
                ),
                evmSyncSource(
                    blockchainType,
                    "Robinhood Chain",
                    listOf(URI("https://rpc.mainnet.chain.robinhood.com"))
                )
            )

            // The official rpc.mainnet.arc.io (and its QuickNode mirror) sit behind Cloudflare
            // geo-blocking, so keyless providers reachable everywhere come first.
            BlockchainType.Arc -> listOf(
                evmSyncSource(
                    blockchainType,
                    "PublicNode",
                    listOf(URI("https://arc-rpc.publicnode.com"))
                ),
                evmSyncSource(
                    blockchainType,
                    "dRPC",
                    listOf(URI("https://arc.drpc.org"), URI("https://rpc.drpc.mainnet.arc.io"))
                ),
                evmSyncSource(
                    blockchainType,
                    "Blockdaemon",
                    listOf(URI("https://rpc.blockdaemon.mainnet.arc.io"))
                ),
                evmSyncSource(
                    blockchainType,
                    "Alchemy",
                    appConfigProvider.alchemyApiKey.map { URI("https://arc-mainnet.g.alchemy.com/v2/$it") },
                    displayUrl = "https://arc-mainnet.g.alchemy.com"
                ),
                evmSyncSource(
                    blockchainType,
                    "Arc",
                    listOf(URI("https://rpc.mainnet.arc.io"))
                )
            )

            BlockchainType.ArbitrumOne -> listOf(
                evmSyncSource(
                    blockchainType,
                    "Arbitrum",
                    listOf(URI("https://arb1.arbitrum.io/rpc"))
                ),
                evmSyncSource(
                    blockchainType,
                    "PublicNode",
                    listOf(URI("https://arbitrum-one-rpc.publicnode.com"))
                )
            )

            BlockchainType.Gnosis -> listOf(
                evmSyncSource(
                    blockchainType,
                    "Gnosis Chain",
                    listOf(URI("https://rpc.gnosischain.com"))
                ),
                evmSyncSource(
                    blockchainType,
                    "dRPC",
                    listOf(URI("https://gnosis.drpc.org"))
                )
            )

            BlockchainType.Fantom -> listOf(
                evmSyncSource(
                    blockchainType,
                    "Fantom Chain",
                    listOf(URI("https://rpc.fantom.network"))
                ),
                evmSyncSource(
                    blockchainType,
                    "Fantom Chain (Mirror)",
                    listOf(URI("https://rpcapi.fantom.network/"))
                ),
                evmSyncSource(
                    blockchainType,
                    "dRPC",
                    listOf(URI("https://fantom.drpc.org"))
                )
            )

            BlockchainType.Tron -> listOf(
                evmSyncSource(
                    blockchainType,
                    "Unstoppable",
                    listOf(URI("https://tron-rpc.unstoppable.money/"))
                ),
                evmSyncSource(
                    blockchainType,
                    "PublicNode",
                    listOf(URI("https://tron-rpc.publicnode.com/"))
                )
            )

            else -> listOf()
        }
    }

    fun customSyncSources(blockchainType: BlockchainType): List<EvmSyncSource> {
        val records = evmSyncSourceStorage.evmSyncSources(blockchainType)
        return try {
            records.mapNotNull { record ->
                val uri = Uri.parse(record.url)
                val isWebSocket = when (uri.scheme) {
                    "http",
                    "https" -> false

                    "ws",
                    "wss" -> true

                    else -> return@mapNotNull null
                }
                EvmSyncSource(
                    id = blockchainType.uid + "|" + record.url,
                    name = uri.host ?: "",
                    uris = listOf(URI(record.url)),
                    isWebSocket = isWebSocket,
                    auth = record.auth,
                )
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun evmSyncSource(
        blockchainType: BlockchainType,
        name: String,
        uris: List<URI>,
        displayUrl: String? = null,
    ) =
        EvmSyncSource(
            id = "${blockchainType.uid}|${name}|${uris.joinToString(separator = ",") { it.toString() }}",
            name = name,
            uris = uris,
            displayUrl = displayUrl,
            headers = if (uris.all(HsApiKey::isOwnHost)) HsApiKey.headers(appConfigProvider.marketApiKey) else emptyMap(),
        )

    fun allSyncSources(blockchainType: BlockchainType): List<EvmSyncSource> =
        defaultSyncSources(blockchainType) + customSyncSources(blockchainType)

    fun getSyncSource(blockchainType: BlockchainType): EvmSyncSource {
        val syncSources = allSyncSources(blockchainType)

        val syncSourceUrl = blockchainSettingsStorage.evmSyncSourceUrl(blockchainType)
        val syncSource = syncSources.firstOrNull { it.uri.toString() == syncSourceUrl }

        return syncSource ?: syncSources[0]
    }

    fun getHttpSyncSource(blockchainType: BlockchainType): EvmSyncSource? {
        val syncSources = allSyncSources(blockchainType)
        blockchainSettingsStorage.evmSyncSourceUrl(blockchainType)?.let { url ->
            syncSources.firstOrNull { it.uri.toString() == url && it.isHttp }?.let { syncSource ->
                return syncSource
            }
        }

        return syncSources.firstOrNull { it.isHttp }
    }

    /** A source the user picked: they chose where to sync from, so Auto-Select stops for this chain. */
    fun save(syncSource: EvmSyncSource, blockchainType: BlockchainType) = synchronized(selectionLock) {
        blockchainSettingsStorage.saveEvmAutoSelect(false, blockchainType)
        saveAutoSelected(syncSource, blockchainType)
    }

    /** A source Auto-Select picked (startup probe); Auto-Select stays on. */
    fun saveAutoSelected(syncSource: EvmSyncSource, blockchainType: BlockchainType) = synchronized(selectionLock) {
        blockchainSettingsStorage.save(syncSource.uri.toString(), blockchainType)
        selectionChanged(blockchainType)
    }

    /**
     * The selected source or the Auto-Select setting of a chain changed: its kit is rebuilt
     * and its source list is drawn again.
     */
    internal fun selectionChanged(blockchainType: BlockchainType) {
        _syncSourceFlow.tryEmit(blockchainType)
        _syncSourcesUpdatedFlow.tryEmit(blockchainType)
    }

    fun saveSyncSource(blockchainType: BlockchainType, url: String, auth: String?) {
        val record = EvmSyncSourceRecord(
            blockchainTypeUid = blockchainType.uid,
            url = url,
            auth = auth
        )

        evmSyncSourceStorage.save(record)

        customSyncSources(blockchainType).firstOrNull { it.uri.toString() == url }?.let {
            save(it, blockchainType)
        }

        _syncSourcesUpdatedFlow.tryEmit(blockchainType)
    }

    fun delete(syncSource: EvmSyncSource, blockchainType: BlockchainType) {
        val isCurrent = getSyncSource(blockchainType) == syncSource

        evmSyncSourceStorage.delete(blockchainType.uid, syncSource.uri.toString())

        if (isCurrent) {
            _syncSourceFlow.tryEmit(blockchainType)
        }

        _syncSourcesUpdatedFlow.tryEmit(blockchainType)
    }
}
