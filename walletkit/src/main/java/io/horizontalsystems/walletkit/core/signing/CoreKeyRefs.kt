package io.horizontalsystems.walletkit.core.signing

import io.horizontalsystems.hdwalletkit.ExtendedKeyCoinType
import io.horizontalsystems.hdwalletkit.HDExtendedKey
import io.horizontalsystems.hdwalletkit.HDWallet.Purpose
import io.horizontalsystems.marketkit.models.BlockchainType
import io.horizontalsystems.walletkit.core.chain.ChainRegistry
import io.horizontalsystems.walletkit.core.isEvm
import io.horizontalsystems.walletkit.entities.Account
import io.horizontalsystems.walletkit.entities.AccountType

/**
 * The keys the EVM chains, Tron and the Bitcoin family derive from an account. The other
 * chains declare theirs through `ChainPlugin.publicKeyRequests`.
 */
object CoreKeyRefs {
    /** How many HD accounts of each Bitcoin-family coin and purpose have their extended public key stored up front. */
    const val BITCOIN_ACCOUNT_COUNT = 10

    private const val TRON_COIN_TYPE = 195

    /** The coin type of every EVM chain the wallet supports; it has no testnet, whose coin type is 1. */
    val evmCoinTypes = listOf(60)

    /** The key of an account that stores a raw secp256k1 private key. */
    val secp256k1AccountKey = KeyRef(SigningCurve.Secp256k1, KeyRef.Source.AccountKey)

    val tron = bip44Address(TRON_COIN_TYPE)

    /** [coinType] is the one of the kit's `Chain`. */
    fun evm(coinType: Int): KeyRef = bip44Address(coinType)

    /** m/purpose'/coin'/account' */
    fun bitcoinAccountPath(purpose: Purpose, coinType: Int, account: Int): List<Int> =
        listOf(KeyRef.hardened(purpose.value), KeyRef.hardened(coinType), KeyRef.hardened(account))

    /** More than one for Bitcoin Cash, whose wallets exist under both. */
    fun bitcoinCoinTypes(blockchainType: BlockchainType): List<Int> = when (blockchainType) {
        BlockchainType.Bitcoin -> listOf(0)
        BlockchainType.Litecoin -> listOf(2)
        BlockchainType.Dash -> listOf(5)
        BlockchainType.BitcoinCash -> listOf(145, 0)
        BlockchainType.ECash -> listOf(899)
        else -> emptyList()
    }

    fun bitcoinPurposes(blockchainType: BlockchainType): List<Purpose> = when (blockchainType) {
        BlockchainType.Bitcoin, BlockchainType.Litecoin ->
            listOf(Purpose.BIP44, Purpose.BIP49, Purpose.BIP84, Purpose.BIP86)
        BlockchainType.BitcoinCash, BlockchainType.ECash, BlockchainType.Dash -> listOf(Purpose.BIP44)
        else -> emptyList()
    }

    /** The public keys of the account for those of [blockchainTypes] that are core chains. */
    fun publicKeyRequests(accountType: AccountType, blockchainTypes: Collection<BlockchainType>): List<PublicKeyRequest> {
        val hasEvm = blockchainTypes.any { it.isEvm }
        val hasTron = BlockchainType.Tron in blockchainTypes

        return when (accountType) {
            is AccountType.Mnemonic -> {
                val keys = evmCoinTypes.filter { hasEvm }.map { evm(it) } + listOfNotNull(tron.takeIf { hasTron })
                val accountPaths = bitcoinAccountPaths(blockchainTypes) { bitcoinPurposes(it) }

                keys.map { PublicKeyRequest(it, PublicKeyRequest.Kind.PublicKey) } +
                    accountPaths.map {
                        PublicKeyRequest(KeyRef.derived(SigningCurve.Secp256k1, it), PublicKeyRequest.Kind.ExtendedPublicKey)
                    }
            }
            is AccountType.EvmPrivateKey -> accountKeyRequest(PublicKeyRequest.Kind.PublicKey).takeIf { hasEvm }
            is AccountType.TronPrivateKey -> accountKeyRequest(PublicKeyRequest.Kind.PublicKey).takeIf { hasTron }
            is AccountType.HdExtendedKey -> extendedKeyRequests(accountType.hdExtendedKey, blockchainTypes)
            else -> null
        } ?: emptyList()
    }

    private fun extendedKeyRequests(key: HDExtendedKey, blockchainTypes: Collection<BlockchainType>): List<PublicKeyRequest>? {
        if (key.isPublic) return null

        return when (key.derivedType) {
            HDExtendedKey.DerivedType.Master ->
                bitcoinAccountPaths(blockchainTypes) { purposes(key, it) }.map {
                    val keyRef = KeyRef(SigningCurve.Secp256k1, KeyRef.Source.ExtendedKeyChild(it))
                    PublicKeyRequest(keyRef, PublicKeyRequest.Kind.ExtendedPublicKey)
                }
            HDExtendedKey.DerivedType.Account ->
                accountKeyRequest(PublicKeyRequest.Kind.ExtendedPublicKey)
                    .takeIf { blockchainTypes.any { type -> purposes(key, type).isNotEmpty() } }
            HDExtendedKey.DerivedType.Bip32 -> null
        }
    }

    private fun accountKeyRequest(kind: PublicKeyRequest.Kind) = listOf(PublicKeyRequest(secp256k1AccountKey, kind))

    /** Without repetitions: Bitcoin Cash shares coin type 0 with Bitcoin. */
    private fun bitcoinAccountPaths(
        blockchainTypes: Collection<BlockchainType>,
        purposes: (BlockchainType) -> List<Purpose>,
    ): List<List<Int>> = blockchainTypes.flatMap { blockchainType ->
        purposes(blockchainType).flatMap { purpose ->
            bitcoinCoinTypes(blockchainType).flatMap { coinType ->
                (0 until BITCOIN_ACCOUNT_COUNT).map { bitcoinAccountPath(purpose, coinType, it) }
            }
        }
    }.distinct()

    /** The purposes an imported extended key opens for a chain. */
    private fun purposes(key: HDExtendedKey, blockchainType: BlockchainType): List<Purpose> {
        val excluded = blockchainType == BlockchainType.Bitcoin && ExtendedKeyCoinType.Bitcoin !in key.coinTypes ||
            blockchainType == BlockchainType.Litecoin && ExtendedKeyCoinType.Litecoin !in key.coinTypes

        return if (excluded) emptyList() else bitcoinPurposes(blockchainType).filter { it in key.purposes }
    }

    /** m/44'/coin'/0'/0/0 */
    private fun bip44Address(coinType: Int) =
        KeyRef.derived(SigningCurve.Secp256k1, bitcoinAccountPath(Purpose.BIP44, coinType, 0) + listOf(0, 0))
}

/**
 * The public keys to store for the account: those of the core chains among the registered
 * ones, then each plugin's, in registration order.
 */
fun ChainRegistry.publicKeyRequests(account: Account): List<PublicKeyRequest> {
    val core = CoreKeyRefs.publicKeyRequests(account.type, all.map { it.blockchainType })

    return (core + all.flatMap { it.publicKeyRequests(account) }).distinct()
}

/** The key the account signs with on an EVM chain of [coinType], `null` for an account that has none. */
fun AccountType.evmSigningKey(coinType: Int): KeyRef? = when (this) {
    is AccountType.Mnemonic -> CoreKeyRefs.evm(coinType)
    is AccountType.EvmPrivateKey -> CoreKeyRefs.secp256k1AccountKey
    else -> null
}

/** The key the account signs with on Tron, `null` for an account that has none. */
fun AccountType.tronSigningKey(): KeyRef? = when (this) {
    is AccountType.Mnemonic -> CoreKeyRefs.tron
    is AccountType.TronPrivateKey -> CoreKeyRefs.secp256k1AccountKey
    else -> null
}
