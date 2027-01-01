package io.horizontalsystems.walletkit.core

import androidx.compose.ui.graphics.Color
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.core.managers.RestoreSettingType
import io.horizontalsystems.walletkit.core.providers.Translator
import io.horizontalsystems.walletkit.entities.AccountType
import io.horizontalsystems.walletkit.entities.BitcoinCashCoinType
import io.horizontalsystems.walletkit.entities.FeePriceScale
import io.horizontalsystems.walletkit.modules.settings.appearance.PriceChangeInterval
import io.horizontalsystems.hdwalletkit.ExtendedKeyCoinType
import io.horizontalsystems.hdwalletkit.HDWallet
import io.horizontalsystems.marketkit.models.Blockchain
import io.horizontalsystems.marketkit.models.BlockchainType
import io.horizontalsystems.marketkit.models.Coin
import io.horizontalsystems.marketkit.models.CoinPrice
import io.horizontalsystems.marketkit.models.FullCoin
import io.horizontalsystems.marketkit.models.HsPointTimePeriod
import io.horizontalsystems.marketkit.models.Token
import io.horizontalsystems.marketkit.models.TokenQuery
import io.horizontalsystems.marketkit.models.TokenType
import io.horizontalsystems.marketkit.models.TopPlatform
import io.horizontalsystems.walletkit.core.chain.ChainRegistry
import java.math.BigDecimal

val Token.protocolType: String?
    get() = tokenQuery.protocolType

val Token.isCustom: Boolean
    get() = coin.uid == tokenQuery.customCoinUid

val Coin.isCustom: Boolean
    get() = uid.startsWith(TokenQuery.customCoinPrefix)

// Synthetic coins (e.g. thorchain-secured-* "Bitcoin (THORChain)", zano-bridged-*)
// duplicate an original coin on another blockchain. The server marks them with a
// coinGeckoId pointing at the original (coinGeckoId != uid). They must be hidden from
// market lists but kept in Coin manager / Receive / Swap for enabling-disabling.
val Coin.isSynthetic: Boolean
    get() {
        val coinGeckoId = coinGeckoId ?: return false
        return coinGeckoId != uid
    }

val Token.isSupported: Boolean
    get() = tokenQuery.isSupported

val Token.iconPlaceholder: Int
    get() = when (type) {
        is TokenType.Eip20 -> blockchainType.tokenIconPlaceholder
        else -> R.drawable.coin_placeholder
    }

// Short label for token badges; the full chain name stays in `BlockchainType.title`.
val TokenQuery.protocolType: String?
    get() = when (tokenType) {
        is TokenType.Native -> {
            when (blockchainType) {
                BlockchainType.Ethereum,
                BlockchainType.BinanceSmartChain,
                BlockchainType.Tron,
                BlockchainType.Ton -> null

                BlockchainType.RobinhoodChain -> "Robinhood"
                else -> blockchainType.title
            }
        }

        is TokenType.Eip20 -> {
            when (blockchainType) {
                BlockchainType.Ethereum -> "ERC20"
                BlockchainType.BinanceSmartChain -> "BEP20"
                BlockchainType.Tron -> "TRC20"
                BlockchainType.RobinhoodChain -> "Robinhood"
                else -> blockchainType.title
            }
        }

        is TokenType.Jetton -> "JETTON"
        else -> blockchainType.title
    }

val TokenQuery.Companion.customCoinPrefix: String
    get() = "custom-"

val TokenQuery.customCoinUid: String
    get() = "${TokenQuery.customCoinPrefix}${id}"

val TokenQuery.isSupported: Boolean
    get() = when (blockchainType) {
        BlockchainType.Bitcoin,
        BlockchainType.Litecoin -> {
            tokenType is TokenType.Derived
        }
        BlockchainType.BitcoinCash -> {
            tokenType is TokenType.AddressTyped || tokenType is TokenType.CashToken
        }
        BlockchainType.ECash,
        BlockchainType.Dash,
        BlockchainType.Zcash -> {
            tokenType is TokenType.Native
        }
        BlockchainType.Ethereum,
        BlockchainType.BinanceSmartChain,
        BlockchainType.Polygon,
        BlockchainType.Optimism,
        BlockchainType.Base,
        BlockchainType.ZkSync,
        BlockchainType.RobinhoodChain,
        BlockchainType.Arc,
        BlockchainType.ArbitrumOne,
        BlockchainType.Gnosis,
        BlockchainType.Fantom,
        BlockchainType.Avalanche -> {
            tokenType is TokenType.Native || tokenType is TokenType.Eip20
        }
        BlockchainType.Solana -> {
            tokenType is TokenType.Native || tokenType is TokenType.Spl
        }
        BlockchainType.Tron -> {
            tokenType is TokenType.Native || tokenType is TokenType.Eip20
        }
        BlockchainType.Ton -> {
            tokenType is TokenType.Native || tokenType is TokenType.Jetton
        }
        BlockchainType.Stellar -> {
            tokenType is TokenType.Native || tokenType is TokenType.Asset
        }
        BlockchainType.Xrp -> {
            tokenType is TokenType.Native || tokenType is TokenType.XrpAsset
        }
        BlockchainType.Near -> {
            tokenType is TokenType.Native || tokenType is TokenType.Nep141
        }
        BlockchainType.Thorchain -> {
            tokenType is TokenType.Native || tokenType is TokenType.ThorchainAsset
        }
        BlockchainType.Mayachain -> {
            tokenType is TokenType.Native
        }
        BlockchainType.Monero -> {
            tokenType is TokenType.Native
        }
        BlockchainType.Zano -> {
            tokenType is TokenType.Native || tokenType is TokenType.ZanoAsset
        }
        is BlockchainType.Unsupported -> false
    }

val Blockchain.description: String
    get() = when (type) {
        BlockchainType.Bitcoin -> "BTC (BIP44, BIP49, BIP84, BIP86)"
        BlockchainType.BitcoinCash -> "BCH (Legacy, CashAddress), CashTokens"
        BlockchainType.ECash -> "XEC"
        BlockchainType.Zcash -> "ZEC"
        BlockchainType.Litecoin -> "LTC (BIP44, BIP49, BIP84, BIP86)"
        BlockchainType.Dash -> "DASH"
        BlockchainType.Ethereum -> "ETH, ERC20 tokens"
        BlockchainType.BinanceSmartChain -> "BNB, BEP20 tokens"
        BlockchainType.Polygon -> "MATIC, ERC20 tokens"
        BlockchainType.Avalanche -> "AVAX, ERC20 tokens"
        BlockchainType.Optimism -> "L2 chain"
        BlockchainType.Base -> "L2 chain"
        BlockchainType.ZkSync -> "L2 chain"
        BlockchainType.RobinhoodChain -> "L2 chain"
        BlockchainType.Arc -> "USDC, ERC20 tokens"
        BlockchainType.ArbitrumOne -> "L2 chain"
        BlockchainType.Solana -> "SOL, SPL tokens"
        BlockchainType.Gnosis -> "xDAI, ERC20 tokens"
        BlockchainType.Fantom -> "FTM, ERC20 tokens"
        BlockchainType.Tron -> "TRX, TRC20 tokens"
        BlockchainType.Ton -> "TON"
        BlockchainType.Stellar -> "XLM, Stellar assets"
        BlockchainType.Xrp -> "XRP, XRPL tokens"
        BlockchainType.Near -> "NEAR, NEP-141 tokens"
        BlockchainType.Thorchain -> "RUNE, THORChain assets"
        BlockchainType.Mayachain -> "CACAO, MayaChain assets"
        BlockchainType.Monero -> "XMR"
        BlockchainType.Zano -> "ZANO"
        else -> ""
    }

fun Blockchain.eip20TokenUrl(address: String) = eip3091url?.replace("\$ref", address)

fun Blockchain.jettonUrl(address: String) = "https://tonviewer.com/$address"
/** XRPL issued-token page on xrpscan, keyed by display code and issuer. */
fun Blockchain.xrpAssetUrl(tokenType: TokenType.XrpAsset): String =
    "https://xrpscan.com/token/${tokenType.displayCode}.${tokenType.issuer}"

/**
 * Human-readable XRPL currency code: 40-hex codes that spell printable ASCII (RLUSD, USDC) are
 * decoded; 3-character codes and opaque hex are returned as is. Mirrors xrpkit's CurrencyCodec.
 */
val TokenType.XrpAsset.displayCode: String
    get() {
        if (currency.length != 40 || !currency.all { it.isDigit() || it.uppercaseChar() in 'A'..'F' }) return currency
        val bytes = currency.chunked(2).map { it.toInt(16) }
        val end = bytes.indexOfFirst { it == 0 }.let { if (it < 0) bytes.size else it }
        if (end == 0) return currency
        val printable = bytes.take(end).all { it in 0x21..0x7E }
        val padded = bytes.drop(end).all { it == 0 }
        return if (printable && padded) String(bytes.take(end).map { it.toChar() }.toCharArray()) else currency
    }

fun Blockchain.nep141TokenUrl(contractId: String) = "https://nearblocks.io/token/$contractId"

fun Blockchain.cashTokenUrl(category: String) = "https://tokenexplorer.cash/?tokenId=$category"

fun Blockchain.assetUrl(code: String, issuer: String) = "https://stellar.expert/explorer/public/asset/$code-$issuer"

val BlockchainType.imageUrl: String
    get() = "https://cdn.blocksdecoded.com/blockchain-icons/32px/$uid@3x.png"

val BlockchainType.restoreSettingTypes: List<RestoreSettingType>
    get() = when (this) {
        BlockchainType.Monero,
        BlockchainType.Zano,
        BlockchainType.Zcash -> listOf(RestoreSettingType.BirthdayHeight)
        BlockchainType.Near -> listOf(RestoreSettingType.NearAccountId)
        else -> listOf()
    }

private val blockchainOrderMap: Map<BlockchainType, Int> by lazy {
    val map = mutableMapOf<BlockchainType, Int>()
    listOf(
        BlockchainType.Bitcoin,
        BlockchainType.Ethereum,
        BlockchainType.Monero,
        BlockchainType.Zcash,
        BlockchainType.Zano,
        BlockchainType.BinanceSmartChain,
        BlockchainType.Solana,
        BlockchainType.Tron,
        BlockchainType.Base,
        BlockchainType.Polygon,
        BlockchainType.ArbitrumOne,
        BlockchainType.Optimism,
        BlockchainType.Stellar,
        BlockchainType.Xrp,
        BlockchainType.Near,
        BlockchainType.Thorchain,
        BlockchainType.Mayachain,
        BlockchainType.Dash,
        BlockchainType.Litecoin,
        BlockchainType.BitcoinCash,
        BlockchainType.Avalanche,
        BlockchainType.Ton,
        BlockchainType.ECash,
        BlockchainType.ZkSync,
        BlockchainType.RobinhoodChain,
        BlockchainType.Arc,
        BlockchainType.Gnosis,
        BlockchainType.Fantom,
    ).forEachIndexed { index, blockchainType ->
        map[blockchainType] = index
    }
    map
}

val BlockchainType.order: Int
    get() = blockchainOrderMap[this] ?: Int.MAX_VALUE

val BlockchainType.tokenIconPlaceholder: Int
    get() = when (this) {
        BlockchainType.Ethereum -> R.drawable.erc20
        BlockchainType.BinanceSmartChain -> R.drawable.bep20
        BlockchainType.Avalanche -> R.drawable.avalanche_erc20
        BlockchainType.Polygon -> R.drawable.polygon_erc20
        BlockchainType.Optimism -> R.drawable.optimism_erc20
        BlockchainType.Base -> R.drawable.base_erc20
        BlockchainType.ZkSync -> R.drawable.zksync_erc20
        BlockchainType.RobinhoodChain -> R.drawable.robinhood_chain
        BlockchainType.Arc -> R.drawable.arc_erc20
        BlockchainType.ArbitrumOne -> R.drawable.arbitrum_erc20
        BlockchainType.Gnosis -> R.drawable.gnosis_erc20
        BlockchainType.Fantom -> R.drawable.fantom_erc20
        BlockchainType.Tron -> R.drawable.tron_trc20
        BlockchainType.Ton -> R.drawable.the_open_network_jetton
        BlockchainType.Stellar -> R.drawable.stellar_asset
        BlockchainType.Xrp -> R.drawable.xrp_asset
        BlockchainType.Near -> R.drawable.near_nep141
        else -> R.drawable.coin_placeholder
    }

val BlockchainType.title: String
    get() = when (this) {
    BlockchainType.Bitcoin -> "Bitcoin"
    BlockchainType.BitcoinCash -> "Bitcoin Cash"
    BlockchainType.ECash -> "Ecash"
    BlockchainType.Litecoin -> "Litecoin"
    BlockchainType.Dash -> "Dash"
    BlockchainType.Zcash -> "Zcash"
    BlockchainType.Ethereum -> "Ethereum"
    BlockchainType.BinanceSmartChain -> "BNB Smart Chain"
    BlockchainType.Polygon -> "Polygon"
    BlockchainType.Avalanche -> "Avalanche"
    BlockchainType.ArbitrumOne -> "Arbitrum"
    BlockchainType.Optimism -> "Optimism"
    BlockchainType.Base -> "Base"
    BlockchainType.ZkSync -> "ZKsync"
    BlockchainType.RobinhoodChain -> "Robinhood Chain"
    BlockchainType.Arc -> "Arc"
    BlockchainType.Solana -> "Solana"
    BlockchainType.Gnosis -> "Gnosis"
    BlockchainType.Fantom -> "Fantom"
    BlockchainType.Tron -> "Tron"
    BlockchainType.Ton -> "Ton"
    BlockchainType.Stellar -> "Stellar"
    BlockchainType.Xrp -> "XRP Ledger"
    BlockchainType.Near -> "NEAR"
    BlockchainType.Thorchain -> "THORChain"
    BlockchainType.Mayachain -> "MayaChain"
    BlockchainType.Monero -> "Monero"
    BlockchainType.Zano -> "Zano"
    is BlockchainType.Unsupported -> this.uid
}


val BlockchainType.brandColor: Color?
    get() = when (this) {
        BlockchainType.Ethereum -> Color(0xFF6B7196)
        BlockchainType.BinanceSmartChain -> Color(0xFFF3BA2F)
        BlockchainType.Polygon -> Color(0xFF8247E5)
        BlockchainType.Avalanche -> Color(0xFFD74F49)
        BlockchainType.Optimism -> Color(0xFFEB3431)
        BlockchainType.Base -> Color(0xFF2759F6)
        BlockchainType.ZkSync -> Color(0xFF8D8FF0)
        BlockchainType.RobinhoodChain -> Color(0xFF00C805)
        BlockchainType.Arc -> Color(0xFF4A7BB7)
        BlockchainType.ArbitrumOne -> Color(0xFF96BEDC)
        else -> null
    }

val BlockchainType.feePriceScale: FeePriceScale
    get() = when (this) {
        BlockchainType.Avalanche -> FeePriceScale.Navax
        else -> FeePriceScale.Gwei
    }

val Long.blockchainTypeFromChainId: BlockchainType?
    get() {
        return chainIdBlockchainTypeMap[this]
    }

val BlockchainType.chainId: Long?
    get() = chainIdBlockchainTypeMap.entries.firstOrNull { it.value == this }?.key

private val chainIdBlockchainTypeMap: Map<Long, BlockchainType> = mapOf(
    1L to BlockchainType.Ethereum,
    56L to BlockchainType.BinanceSmartChain,
    137L to BlockchainType.Polygon,
    43114L to BlockchainType.Avalanche,
    10L to BlockchainType.Optimism,
    42161L to BlockchainType.ArbitrumOne,
    100L to BlockchainType.Gnosis,
    250L to BlockchainType.Fantom,
    8453L to BlockchainType.Base,
    324L to BlockchainType.ZkSync,
    4663L to BlockchainType.RobinhoodChain,
    5042L to BlockchainType.Arc,
)

// Contract that exposes the native coin through an ERC-20 interface over the same balance.
// ZkSync reports plain ETH movements as ERC-20 transfers of its L2 ETH system contract; Arc
// predeploys a 6-decimal ERC-20 view of its 18-decimal native USDC. Neither is a separate
// token, so it must never be enabled as one.
val BlockchainType.nativeTokenContractAddress: String?
    get() = when (this) {
        BlockchainType.ZkSync -> "0x000000000000000000000000000000000000800a"
        BlockchainType.Arc -> "0x3600000000000000000000000000000000000000"
        else -> null
    }

// Arc also mirrors every native value movement as a Transfer log from this system address.
// It is not a contract; the amount is already covered by the transaction value or an
// internal transaction, so its events are dropped from history and never treated as a token.
const val ARC_NATIVE_TRANSFER_LOG_ADDRESS = "0xfffffffffffffffffffffffffffffffffffffffe"

// Contract addresses whose Transfer logs must never be auto-enabled as ERC-20 wallets.
val BlockchainType.blockedEip20Addresses: Set<String>
    get() = when (this) {
        BlockchainType.Arc -> setOf(nativeTokenContractAddress!!, ARC_NATIVE_TRANSFER_LOG_ADDRESS)
        else -> setOfNotNull(nativeTokenContractAddress)
    }

val BlockchainType.isEvm: Boolean
    get() = when (this) {
        BlockchainType.ArbitrumOne,
        BlockchainType.Avalanche,
        BlockchainType.Base,
        BlockchainType.BinanceSmartChain,
        BlockchainType.Ethereum,
        BlockchainType.Fantom,
        BlockchainType.Gnosis,
        BlockchainType.Optimism,
        BlockchainType.Polygon,
        BlockchainType.ZkSync,
        BlockchainType.RobinhoodChain,
        BlockchainType.Arc,
            -> true

        BlockchainType.Bitcoin,
        BlockchainType.BitcoinCash,
        BlockchainType.Dash,
        BlockchainType.ECash,
        BlockchainType.Litecoin,
        BlockchainType.Solana,
        BlockchainType.Stellar,
        BlockchainType.Xrp,
        BlockchainType.Near,
        BlockchainType.Thorchain,
        BlockchainType.Mayachain,
        BlockchainType.Ton,
        BlockchainType.Tron,
        is BlockchainType.Unsupported,
        BlockchainType.Zcash,
        BlockchainType.Monero,
        BlockchainType.Zano,
            -> false
    }

fun BlockchainType.supports(accountType: AccountType): Boolean {
    return when (accountType) {
        is AccountType.Mnemonic -> {
            when (this) {
                BlockchainType.ArbitrumOne,
                BlockchainType.Avalanche,
                BlockchainType.Base,
                BlockchainType.BinanceSmartChain,
                BlockchainType.Bitcoin,
                BlockchainType.BitcoinCash,
                BlockchainType.Dash,
                BlockchainType.ECash,
                BlockchainType.Ethereum,
                BlockchainType.Fantom,
                BlockchainType.Gnosis,
                BlockchainType.Litecoin,
                BlockchainType.Monero,
                BlockchainType.Zano,
                BlockchainType.Optimism,
                BlockchainType.Polygon,
                BlockchainType.Solana,
                BlockchainType.Stellar,
                BlockchainType.Xrp,
                BlockchainType.Near,
                BlockchainType.Thorchain,
                BlockchainType.Mayachain,
                BlockchainType.Ton,
                BlockchainType.Tron,
                BlockchainType.Zcash,
                BlockchainType.ZkSync,
                BlockchainType.RobinhoodChain,
                BlockchainType.Arc -> true
                is BlockchainType.Unsupported -> false
            }
        }
        is AccountType.HdExtendedKey -> {
            val coinTypes = accountType.hdExtendedKey.coinTypes
            when (this) {
                BlockchainType.Bitcoin -> coinTypes.contains(ExtendedKeyCoinType.Bitcoin)
                BlockchainType.Litecoin -> coinTypes.contains(ExtendedKeyCoinType.Litecoin)
                BlockchainType.BitcoinCash,
                BlockchainType.Dash,
                BlockchainType.ECash -> coinTypes.contains(ExtendedKeyCoinType.Bitcoin) && accountType.hdExtendedKey.purposes.contains(HDWallet.Purpose.BIP44)
                else -> false
            }
        }

        is AccountType.BitcoinAddress -> {
            this === accountType.blockchainType
        }

        is AccountType.EvmAddress ->
            this == BlockchainType.Ethereum
                    || this == BlockchainType.BinanceSmartChain
                    || this == BlockchainType.Polygon
                    || this == BlockchainType.Avalanche
                    || this == BlockchainType.Optimism
                    || this == BlockchainType.Base
                    || this == BlockchainType.ZkSync
                    || this == BlockchainType.RobinhoodChain
                    || this == BlockchainType.Arc
                    || this == BlockchainType.ArbitrumOne
                    || this == BlockchainType.Gnosis
                    || this == BlockchainType.Fantom
        is AccountType.EvmPrivateKey -> {
            this == BlockchainType.Ethereum
                    || this == BlockchainType.BinanceSmartChain
                    || this == BlockchainType.Polygon
                    || this == BlockchainType.Avalanche
                    || this == BlockchainType.Optimism
                    || this == BlockchainType.Base
                    || this == BlockchainType.ZkSync
                    || this == BlockchainType.RobinhoodChain
                    || this == BlockchainType.Arc
                    || this == BlockchainType.ArbitrumOne
                    || this == BlockchainType.Gnosis
                    || this == BlockchainType.Fantom
        }
        is AccountType.TronPrivateKey -> {
            this == BlockchainType.Tron
        }
        is AccountType.SolanaAddress ->
            this == BlockchainType.Solana

        is AccountType.TronAddress ->
            this == BlockchainType.Tron

        is AccountType.TonAddress ->
            this == BlockchainType.Ton

        is AccountType.StellarAddress ->
            this == BlockchainType.Stellar

        is AccountType.StellarSecretKey ->
            this == BlockchainType.Stellar

        is AccountType.XrpAddress ->
            this == BlockchainType.Xrp

        is AccountType.NearAddress ->
            this == BlockchainType.Near

        is AccountType.ThorchainAddress ->
            this == BlockchainType.Thorchain

        is AccountType.MayachainAddress ->
            this == BlockchainType.Mayachain

        is AccountType.MoneroWatchAccount ->
            this == BlockchainType.Monero

        is AccountType.MoneroMnemonic ->
            this == BlockchainType.Monero

        is AccountType.ZcashViewingKey ->
            this == BlockchainType.Zcash

        // Passkey smart-account: ERC-4337 Kernel on the supported EVM chains and GasFree on Tron.
        is AccountType.Passkey ->
            this == BlockchainType.Ethereum
                    || this == BlockchainType.BinanceSmartChain
                    || this == BlockchainType.Base
                    || this == BlockchainType.Tron
    }
}

val TokenType.order: Int
    get() {
        return when (this) {
            TokenType.Native -> 0
            is TokenType.Derived -> derivation.accountTypeDerivation.order
            is TokenType.AddressTyped -> type.bitcoinCashCoinType.order
            else -> Int.MAX_VALUE
        }
    }

val TokenType.derivation: TokenType.Derivation?
    get() = when (this) {
        is TokenType.Derived -> this.derivation
        else -> null
    }

val TokenType.bitcoinCashCoinType: TokenType.AddressType?
    get() = when (this) {
        is TokenType.AddressTyped -> this.type
        else -> null
    }

val Coin.imageUrl: String
    get() = "https://cdn.blocksdecoded.com/coin-icons/32px/$uid@3x.png"

val Coin.alternativeImageUrl: String?
    get() = image

val Coin.imagePlaceholder: Int
    get() = R.drawable.coin_placeholder

val TopPlatform.imageUrl
    get() = "https://cdn.blocksdecoded.com/blockchain-icons/32px/${blockchain.uid}@3x.png"

val FullCoin.supportedTokens
    get() = tokens
        .filter { it.isSupported }
        .sortedWith(compareBy({ it.type.order }, { it.blockchain.type.order }))

val FullCoin.iconPlaceholder: Int
    get() = if (tokens.size == 1) {
        tokens.first().iconPlaceholder
    } else {
        R.drawable.coin_placeholder
    }

fun Token.supports(accountType: AccountType): Boolean {
    return when (accountType) {
        is AccountType.BitcoinAddress -> {
            tokenQuery.tokenType == accountType.tokenType
        }

        is AccountType.HdExtendedKey -> {
            when (blockchainType) {
                BlockchainType.Bitcoin,
                BlockchainType.Litecoin -> {
                    val type = type
                    if (type is TokenType.Derived) {
                        if (!accountType.hdExtendedKey.purposes.contains(type.derivation.purpose)) {
                            false
                        } else if (blockchainType == BlockchainType.Bitcoin) {
                            accountType.hdExtendedKey.coinTypes.contains(ExtendedKeyCoinType.Bitcoin)
                        } else {
                            accountType.hdExtendedKey.coinTypes.contains(ExtendedKeyCoinType.Litecoin)
                        }
                    } else {
                        false
                    }
                }

                BlockchainType.BitcoinCash,
                BlockchainType.ECash,
                BlockchainType.Dash -> {
                    accountType.hdExtendedKey.purposes.contains(HDWallet.Purpose.BIP44)
                }

                else -> false
            }
        }

        else -> true
    }
}

fun FullCoin.eligibleTokens(accountType: AccountType): List<Token> {
    return supportedTokens
        .filter { it.supports(accountType) && it.blockchainType.supports(accountType) }
}

val HsPointTimePeriod.title: Int
    get() = when(this){
        HsPointTimePeriod.Minute30 -> R.string.Coin_Analytics_Period_30m
        HsPointTimePeriod.Hour1 -> R.string.Coin_Analytics_Period_1h
        HsPointTimePeriod.Hour4 -> R.string.Coin_Analytics_Period_4h
        HsPointTimePeriod.Hour8 ->R.string.Coin_Analytics_Period_8h
        HsPointTimePeriod.Day1 -> R.string.Coin_Analytics_Period_1d
        HsPointTimePeriod.Week1 -> R.string.Coin_Analytics_Period_1w
        HsPointTimePeriod.Month1 -> R.string.Coin_Analytics_Period_1m
    }

val TokenType.Derivation.purpose: HDWallet.Purpose
    get() = when (this) {
        TokenType.Derivation.Bip44 -> HDWallet.Purpose.BIP44
        TokenType.Derivation.Bip49 -> HDWallet.Purpose.BIP49
        TokenType.Derivation.Bip84 -> HDWallet.Purpose.BIP84
        TokenType.Derivation.Bip86 -> HDWallet.Purpose.BIP86
    }

val TokenType.Derivation.accountTypeDerivation: AccountType.Derivation
    get() = when (this) {
        TokenType.Derivation.Bip44 -> AccountType.Derivation.bip44
        TokenType.Derivation.Bip49 -> AccountType.Derivation.bip49
        TokenType.Derivation.Bip84 -> AccountType.Derivation.bip84
        TokenType.Derivation.Bip86 -> AccountType.Derivation.bip86
    }

val TokenType.AddressType.bitcoinCashCoinType: BitcoinCashCoinType
    get() = when (this) {
        TokenType.AddressType.Type0 -> BitcoinCashCoinType.type0
        TokenType.AddressType.Type145 -> BitcoinCashCoinType.type145
    }

private val noBadgeCoinCodes by lazy {
    listOf("AVAX", "XLM", "DASH", "ZEC", "XMR", "XEC", "POL", "SOL", "XDAI", "FTM", "RUNE", "CACAO", "XRP", "ZANO", "NEAR")
}

val Token.coinCodeWithNetwork: String
    get() = "${coin.code} (${blockchain.name})"

val Token.badge: String?
    get() {
        val tokenType = type
        return if (tokenType is TokenType.Native && noBadgeCoinCodes.contains(coin.code)) {
            null
        } else if (tokenType is TokenType.Derived) {
            tokenType.derivation.accountTypeDerivation.value.uppercase()
        } else if (tokenType is TokenType.AddressTyped) {
            tokenType.type.bitcoinCashCoinType.value.uppercase()
        } else {
            protocolType?.replaceFirstChar(Char::uppercase)
        }
    }

val BlockchainType.nativeTokenQueries: List<TokenQuery>
    get() = when (this) {
        BlockchainType.Bitcoin,
        BlockchainType.Litecoin -> {
            TokenType.Derivation.values().map {
                TokenQuery(this, TokenType.Derived(it))
            }
        }
        BlockchainType.BitcoinCash -> {
            TokenType.AddressType.values().map {
                TokenQuery(this, TokenType.AddressTyped(it))
            }
        }
        else -> {
            listOf(TokenQuery(this, TokenType.Native))
        }
    }

val BlockchainType.defaultTokenQuery: TokenQuery
    get() = when (this) {
        BlockchainType.Bitcoin,
        BlockchainType.Litecoin -> {
            TokenQuery(this, TokenType.Derived(TokenType.Derivation.Bip84))
        }
        BlockchainType.BitcoinCash -> {
            TokenQuery(this, TokenType.AddressTyped(TokenType.AddressType.Type145))
        }
        else -> {
            TokenQuery(this, TokenType.Native)
        }
    }

val TokenType.title: String
    get() = when (this) {
        is TokenType.Derived -> derivation.accountTypeDerivation.rawName
        is TokenType.AddressTyped -> type.bitcoinCashCoinType.title
        else -> ""
    }

val TokenType.description: String
    get() = when (this) {
        is TokenType.Derived -> derivation.accountTypeDerivation.addressType + derivation.accountTypeDerivation.recommended
        is TokenType.AddressTyped -> Translator.getString(type.bitcoinCashCoinType.description)
        else -> ""
    }

val TokenType.isDefault
    get() = when (this) {
        is TokenType.Derived -> derivation.accountTypeDerivation == AccountType.Derivation.default
        is TokenType.AddressTyped -> type.bitcoinCashCoinType == BitcoinCashCoinType.default
        else -> false
    }

val TokenType.isNative: Boolean
    get() = this is TokenType.Native || this is TokenType.Derived || this is TokenType.AddressTyped

val TokenType.meta: String?
    get() = when (this) {
        is TokenType.Derived -> this.derivation.name
        is TokenType.AddressTyped -> this.type.name
        // The tokens are in the same transactions as the coin
        is TokenType.CashToken -> TokenType.AddressType.Type145.name
        is TokenType.ZanoAsset -> this.reference
        is TokenType.ThorchainAsset -> this.denom
        else -> null
    }

val BlockchainType.Companion.supported: List<BlockchainType>
    get() = listOf(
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
        BlockchainType.Fantom,
    ).plus(ChainRegistry.all.map { it.blockchainType }).distinct()

val CoinPrice.diff: BigDecimal?
    get() = when (App.priceManager.priceChangeInterval) {
        PriceChangeInterval.LAST_24H -> diff24h
        PriceChangeInterval.FROM_UTC_MIDNIGHT -> diff1d
    }
