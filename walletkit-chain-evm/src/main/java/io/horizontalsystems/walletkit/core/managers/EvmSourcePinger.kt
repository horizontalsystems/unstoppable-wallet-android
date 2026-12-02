package io.horizontalsystems.walletkit.core.managers

import com.google.gson.JsonParser
import io.horizontalsystems.walletkit.entities.EvmSyncSource
import io.horizontalsystems.marketkit.models.BlockchainType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.Credentials
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URI
import java.util.concurrent.TimeUnit

/**
 * Probes EVM sync sources with eth_blockNumber for the Auto-Select startup re-pick. Goes through
 * the process-wide proxy like every other client, so it follows Tor when that is on.
 */
object EvmSourcePinger {

    private val client by lazy {
        OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .callTimeout(5, TimeUnit.SECONDS)
            .build()
    }

    private val jsonMediaType = "application/json".toMediaType()
    private const val BLOCK_NUMBER_REQUEST = """{"jsonrpc":"2.0","id":1,"method":"eth_blockNumber","params":[]}"""

    suspend fun probe(sources: List<EvmSyncSource>): List<SourceProbe<EvmSyncSource>> = coroutineScope {
        sources.map { source -> async { probe(source) } }.awaitAll()
    }

    // Every URI of the source is asked, all at once: asked in turn, one that stays silent
    // would use up the time the probe has before the next is reached
    private suspend fun probe(source: EvmSyncSource): SourceProbe<EvmSyncSource> = coroutineScope {
        sourceProbe(source, source.uris.map { uri -> async { ask(source, uri) } }.awaitAll())
    }

    /** What one URI of a source answered. */
    internal sealed class UriAnswer {
        data class Height(val elapsedMs: Double, val height: Long) : UriAnswer()
        data class Failed(val failure: ProbeFailure) : UriAnswer()
    }

    /**
     * A source from what its URIs answered, in the source's order. ethereum-kit goes through
     * a source's URIs in that order and stays with the one that answers, so the source is as
     * good as its first URI that answered. It has failed only when none did, and then for the
     * reason its first URI gave.
     */
    internal fun sourceProbe(source: EvmSyncSource, answers: List<UriAnswer>): SourceProbe<EvmSyncSource> =
        answers.filterIsInstance<UriAnswer.Height>().firstOrNull()
            ?.let { SourceProbe(source, it.elapsedMs, it.height) }
            ?: SourceProbe(
                source, null, null,
                answers.filterIsInstance<UriAnswer.Failed>().firstOrNull()?.failure ?: ProbeFailure.Network,
            )

    private suspend fun ask(source: EvmSyncSource, uri: URI): UriAnswer = withContext(Dispatchers.IO) {
        try {
            val start = System.nanoTime()
            client.newCall(request(source, uri)).execute().use { response ->
                val body = response.body?.string()
                // Taken once the answer is read: the headers can arrive long before it
                val elapsedMs = (System.nanoTime() - start) / 1_000_000.0
                answer(response.isSuccessful, body, elapsedMs)
            }
        } catch (_: Exception) {
            // Whatever the request fails with, the source did not answer it
            UriAnswer.Failed(ProbeFailure.Network)
        }
    }

    // An HTTP error, an answer that is not the JSON it should be, and JSON without a height
    // are three different failures
    internal fun answer(successful: Boolean, body: String?, elapsedMs: Double): UriAnswer = when {
        !successful -> UriAnswer.Failed(ProbeFailure.Network)
        else -> try {
            height(body)?.let { UriAnswer.Height(elapsedMs, it) } ?: UriAnswer.Failed(ProbeFailure.NoData)
        } catch (_: RuntimeException) {
            UriAnswer.Failed(ProbeFailure.InvalidResponse)
        }
    }

    private fun height(body: String?): Long? =
        body?.let { JsonParser.parseString(it).asJsonObject.get("result") }
            ?.takeUnless { it.isJsonNull }
            ?.let { it.asString.removePrefix("0x").toLong(16) }

    // Sends the source's auth and headers the way ethereum-kit does, or a source that needs
    // them would always look dead.
    internal fun request(source: EvmSyncSource, uri: URI = source.uri): Request =
        Request.Builder()
            .url(uri.toString())
            .apply { source.headers.forEach { (name, value) -> header(name, value) } }
            .apply { source.auth?.let { header("Authorization", Credentials.basic("", it)) } }
            .post(BLOCK_NUMBER_REQUEST.toRequestBody(jsonMediaType))
            .build()

    /**
     * How far behind the best reported height a source may be and still count as current:
     * about a minute of blocks, since the probes answer at slightly different moments.
     */
    fun lagThreshold(blockchainType: BlockchainType): Long = when (blockchainType) {
        BlockchainType.Ethereum -> 5
        BlockchainType.Gnosis -> 12
        BlockchainType.Polygon,
        BlockchainType.Avalanche,
        BlockchainType.Optimism,
        BlockchainType.Base -> 30
        BlockchainType.Fantom,
        BlockchainType.ZkSync -> 60
        BlockchainType.BinanceSmartChain -> 80
        BlockchainType.Arc -> 120
        BlockchainType.ArbitrumOne,
        BlockchainType.RobinhoodChain -> 240
        else -> 60
    }
}
