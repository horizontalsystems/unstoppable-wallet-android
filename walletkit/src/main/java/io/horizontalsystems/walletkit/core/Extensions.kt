package io.horizontalsystems.walletkit.core

import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.core.sorting.FullCoinSortContext
import io.horizontalsystems.walletkit.core.sorting.SortCriterion
import io.horizontalsystems.walletkit.core.sorting.sortedByCriteria
import io.horizontalsystems.walletkit.modules.market.topplatforms.Platform
import io.horizontalsystems.hdwalletkit.Language
import io.horizontalsystems.hodler.LockTimeInterval
import io.horizontalsystems.marketkit.models.BlockchainType
import io.horizontalsystems.marketkit.models.CoinCategory
import io.horizontalsystems.marketkit.models.CoinInvestment
import io.horizontalsystems.marketkit.models.CoinTreasury
import io.horizontalsystems.marketkit.models.FullCoin
import kotlinx.coroutines.CancellationException
import java.math.BigInteger
import kotlinx.coroutines.delay
import java.util.Optional
import kotlinx.coroutines.flow.Flow
import timber.log.Timber

val <T> Optional<T>.orNull: T?
    get() = when {
        isPresent -> get()
        else -> null
    }

val Platform.iconUrl: String
    get() = "https://cdn.blocksdecoded.com/blockchain-icons/32px/$uid@3x.png"

val String.coinIconUrl: String
    get() = "https://cdn.blocksdecoded.com/coin-icons/32px/$this@3x.png"

val String.fiatIconUrl: String
    get()= "https://cdn.blocksdecoded.com/fiat-icons/$this@3x.png"

val CoinCategory.imageUrl: String
    get() = "https://cdn.blocksdecoded.com/category-icons/$uid@3x.png"

val CoinInvestment.Fund.logoUrl: String
    get() = "https://cdn.blocksdecoded.com/fund-icons/$uid@3x.png"

val CoinTreasury.logoUrl: String
    get() = "https://cdn.blocksdecoded.com/treasury-icons/$fundUid@3x.png"

fun List<FullCoin>.sortedByFilter(filter: String): List<FullCoin> {
    val base = listOf(SortCriterion.MarketCapRank, SortCriterion.NameAscending)
    val criteria = if (filter.isNotBlank()) listOf(SortCriterion.FilterRelevance) + base else base
    return sortedByCriteria(criteria, FullCoinSortContext(filter = filter))
}

val Language.displayNameStringRes: Int
    get() = when (this) {
        Language.English -> R.string.Language_English
        Language.Japanese -> R.string.Language_Japanese
        Language.Korean -> R.string.Language_Korean
        Language.Spanish -> R.string.Language_Spanish
        Language.SimplifiedChinese -> R.string.Language_SimplifiedChinese
        Language.TraditionalChinese -> R.string.Language_TraditionalChinese
        Language.French -> R.string.Language_French
        Language.Italian -> R.string.Language_Italian
        Language.Czech -> R.string.Language_Czech
        Language.Portuguese -> R.string.Language_Portuguese
    }

// String

fun String.hexToByteArray(): ByteArray {
    return ByteArray(this.length / 2) {
        this.substring(it * 2, it * 2 + 2).toInt(16).toByte()
    }
}

// ByteArray

fun ByteArray.toRawHexString(): String {
    return this.joinToString(separator = "") {
        it.toInt().and(0xff).toString(16).padStart(2, '0')
    }
}

// BigInteger

private const val PRIVATE_KEY_SIZE = 32

// secp256k1 private key as raw 32-byte big-endian, the form iOS backups and key screens use;
// BigInteger.toByteArray() yields 33 bytes (sign byte) or fewer than 32 (leading zeros)
fun BigInteger.toPrivateKeyBytes(): ByteArray {
    require(signum() >= 0 && bitLength() <= PRIVATE_KEY_SIZE * 8) { "Invalid private key" }
    val raw = toByteArray()
    return when {
        raw.size == PRIVATE_KEY_SIZE -> raw
        raw.size > PRIVATE_KEY_SIZE -> raw.copyOfRange(raw.size - PRIVATE_KEY_SIZE, raw.size)
        else -> ByteArray(PRIVATE_KEY_SIZE - raw.size) + raw
    }
}

fun ByteArray?.toHexString(): String {
    val rawHex = this?.toRawHexString() ?: return ""
    return "0x$rawHex"
}

fun String.stripHexPrefix(): String = removePrefix("0x")

fun String.hexStringToByteArray(): ByteArray {
    val cleaned = removePrefix("0x")
    require(cleaned.length % 2 == 0) { "Invalid hex string length" }
    return ByteArray(cleaned.length / 2) { i ->
        ((Character.digit(cleaned[i * 2], 16) shl 4) + Character.digit(cleaned[i * 2 + 1], 16)).toByte()
    }
}

fun String.hexStringToByteArrayOrNull(): ByteArray? = try {
    hexStringToByteArray()
} catch (e: Exception) {
    null
}

fun LockTimeInterval?.stringResId(): Int {
    return when (this) {
        LockTimeInterval.hour -> R.string.Send_LockTime_Hour
        LockTimeInterval.month -> R.string.Send_LockTime_Month
        LockTimeInterval.halfYear -> R.string.Send_LockTime_HalfYear
        LockTimeInterval.year -> R.string.Send_LockTime_Year
        null -> R.string.Send_LockTime_Off
    }
}

/**
 * An address, hash, id or memo cut to its first and last six characters. A scheme in front
 * of a colon (`bitcoincash:`, `ecash:`) is kept whole and only what follows it is cut, so the
 * visible characters are always the value's own.
 */
fun String.shorten(): String {
    val characters = 6
    val schemeLength = indexOf(':') + 1
    val scheme = take(schemeLength)
    val body = drop(schemeLength)

    return if (body.length > characters * 2) {
        scheme + body.take(characters) + "…" + body.takeLast(characters)
    } else {
        this
    }
}

suspend fun <T> retryWhen(
    times: Int,
    predicate: suspend (cause: Throwable) -> Boolean,
    block: suspend () -> T
): T {
    repeat(times - 1) {
        try {
            return block()
        } catch (e: Throwable) {
            if (!predicate(e)) {
                throw e
            }
        }
        delay(1000)
    }
    return block()
}

val BlockchainType.blockTime : Long?
    get() = when (this) {
        BlockchainType.Ethereum -> 12
        BlockchainType.BinanceSmartChain,
        BlockchainType.Tron,
            -> 3

        BlockchainType.Polygon,
        BlockchainType.Avalanche,
        BlockchainType.Optimism,
        BlockchainType.ArbitrumOne,
        BlockchainType.Fantom,
        BlockchainType.Base,
        BlockchainType.ZkSync,
        BlockchainType.RobinhoodChain,
            -> 2

        // Arc produces sub-second blocks
        BlockchainType.Arc -> 1

        BlockchainType.Gnosis,
        BlockchainType.Stellar,
        BlockchainType.Ton,
            -> 5

        // XRPL ledgers close every 3-5 seconds
        BlockchainType.Xrp -> 4

        // NEAR produces a block about every 0.6 seconds
        BlockchainType.Near -> 1

        BlockchainType.Bitcoin,
        BlockchainType.BitcoinCash,
        BlockchainType.ECash,
            -> 600

        BlockchainType.Dash,
        BlockchainType.Litecoin,
            -> 150

        BlockchainType.Zcash -> 75

        BlockchainType.Monero -> 120

        BlockchainType.Zano -> 60

        BlockchainType.ArbitrumOne -> 1

        else -> null
    }

/**
 * Collects the flow, containing non-cancellation failures from both the upstream flow and
 * the [action] handler, so one bad update or a failing source cannot cancel sibling
 * coroutines in a shared scope. A handler failure keeps the collector alive; an upstream
 * failure ends this collector only.
 */
suspend fun <T> Flow<T>.collectSafely(action: suspend (T) -> Unit) {
    try {
        collect { value ->
            try {
                action(value)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.e(e, "collectSafely: update handler failed")
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Timber.e(e, "collectSafely: upstream flow failed")
    }
}
