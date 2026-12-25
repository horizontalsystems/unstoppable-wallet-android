package io.horizontalsystems.walletkit.entities

import java.util.Locale
import io.horizontalsystems.walletkit.core.managers.BirthdayHeightHelper
import io.horizontalsystems.hdwalletkit.HDExtendedKey
import io.horizontalsystems.hdwalletkit.HDWallet
import io.horizontalsystems.hdwalletkit.Language
import io.horizontalsystems.hdwalletkit.Mnemonic
import io.horizontalsystems.hdwalletkit.WordList
import io.horizontalsystems.marketkit.models.BlockchainType
import io.horizontalsystems.marketkit.models.TokenType
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.core.managers.PassphraseValidator
import io.horizontalsystems.walletkit.core.providers.Translator
import io.horizontalsystems.walletkit.core.title
import io.horizontalsystems.walletkit.serializers.BigIntegerSerializer
import kotlinx.serialization.Serializable
import java.math.BigInteger
import java.text.Normalizer

@Serializable
data class Account(
    val id: String,
    val name: String,
    val type: AccountType,
    val origin: AccountOrigin,
    val level: Int,
    val isBackedUp: Boolean = false,
    val isFileBackedUp: Boolean = false,
) {

    val hasAnyBackup = isBackedUp || isFileBackedUp

    val isWatchAccount: Boolean
        get() = type.isWatchAccountType

    val watchAccountAddress: String?
        get() = type.watchAccountAddress

    val nonStandard: Boolean by lazy {
        if (type is AccountType.Mnemonic) {
            val words = type.words.joinToString(separator = " ")
            val passphrase = type.passphrase
            val normalizedWords = words.normalizeNFKD()
            val normalizedPassphrase = passphrase.normalizeNFKD()

            when {
                words != normalizedWords -> true
                passphrase != normalizedPassphrase -> true
                else -> try {
                    Mnemonic().validateStrict(type.words)
                    false
                } catch (exception: Exception) {
                    true
                }
            }
        } else {
            false
        }
    }

    val nonRecommended: Boolean by lazy {
        if (type is AccountType.Mnemonic) {
            val englishWords = WordList.wordList(Language.English).validWords(type.words)
            val standardPassphrase = PassphraseValidator().containsValidCharacters(type.passphrase)
            !englishWords || !standardPassphrase
        } else {
            false
        }
    }

    override fun equals(other: Any?): Boolean {
        if (other is Account) {
            return id == other.id
        }

        return false
    }

    override fun hashCode(): Int {
        return id.hashCode()
    }
}

sealed class CexType {
    class Binance(val apiKey: String, val secretKey: String) : CexType()

    fun serialized() = when (this) {
        is Binance -> listOf("binance", apiKey, secretKey).joinToString(dataSeparator)
    }

    fun sameType(other: CexType): Boolean {
        return when (this) {
            is Binance -> other is Binance
        }
    }

    fun name(): String {
        return when (this) {
            is Binance -> "Binance"
        }
    }

    companion object {
        fun deserialize(value: String): CexType? {
            val parts = value.split(dataSeparator)

            return when (parts[0]) {
                "binance" -> Binance(parts[1], parts[2])
                else -> null
            }

        }

        private val dataSeparator = "@"
    }
}

@Serializable
sealed class AccountType {

    @Serializable
    data class EvmAddress(val address: String) : AccountType()

    @Serializable
    data class SolanaAddress(val address: String) : AccountType()

    @Serializable
    data class TronAddress(val address: String) : AccountType()

    @Serializable
    data class TonAddress(val address: String) : AccountType()

    @Serializable
    data class StellarAddress(val address: String) : AccountType()

    @Serializable
    data class XrpAddress(val address: String) : AccountType()

    @Serializable
    data class NearAddress(val address: String) : AccountType()

    @Serializable
    data class ThorchainAddress(val address: String) : AccountType()

    @Serializable
    data class MayachainAddress(val address: String) : AccountType()

    @Serializable
    data class BitcoinAddress(
        val address: String,
        val blockchainType: BlockchainType,
        val tokenType: TokenType,
    ) : AccountType() {

        val serialized: String
            get() = "$address|${blockchainType.uid}|${tokenType.id}"

        companion object {
            fun fromSerialized(serialized: String): BitcoinAddress {
                val split = serialized.split("|")
                return BitcoinAddress(
                    split[0],
                    BlockchainType.fromUid(split[1]),
                    TokenType.fromId(split[2])!!
                )
            }
        }
    }

    @Serializable
    data class MoneroWatchAccount(
        val address: String,
        val privateViewKey: String,
        val restoreHeight: Long
    ) : AccountType() {

        val serialized: String
            get() = "$address|$privateViewKey|$restoreHeight"

        companion object {
            fun fromSerialized(serialized: String): MoneroWatchAccount {
                val split = serialized.split("|")
                require(split.size == 3) { "Invalid Monero watch wallet serialization format" }
                return MoneroWatchAccount(
                    address = split[0],
                    privateViewKey = split[1],
                    restoreHeight = split[2].toLong()
                )
            }
        }
    }

    // Zcash Unified Full Viewing Key (ZIP 316): sees every pool's incoming and outgoing
    // transactions but cannot spend.
    @Serializable
    data class ZcashViewingKey(
        val ufvk: String,
        val birthdayHeight: Long
    ) : AccountType() {

        val serialized: String
            get() = "$ufvk|$birthdayHeight"

        override fun toString() = "ZcashViewingKey(ufvk=***, birthdayHeight=$birthdayHeight)"

        companion object {
            /**
             * [input] as the wallet stores a viewing key. Bech32m is valid in all lower or all
             * upper case; lower case gives the key one stored form however it was typed. It
             * does not stop the same key from being imported twice: a watch account's id is
             * random, and nothing compares the stored keys.
             */
            fun normalized(input: String): String = input.lowercase(Locale.ROOT)

            fun fromSerialized(serialized: String): ZcashViewingKey {
                val split = serialized.split("|")
                require(split.size == 2) { "Invalid Zcash viewing key serialization format" }
                // The height sits in plain text in a backup file, so an unusable value restores
                // from the chain's minimum instead of sending the wallet syncing into the future.
                return ZcashViewingKey(
                    ufvk = split[0],
                    birthdayHeight = split[1].toLongOrNull()
                        ?.takeIf { it in 0..BirthdayHeightHelper.MAX_BIRTHDAY_HEIGHT } ?: 0
                )
            }
        }
    }

    @Serializable
    data class Mnemonic(val words: List<String>, val passphrase: String) : AccountType() {
        val seed by lazy { Mnemonic().toSeed(words, passphrase) }

        override fun equals(other: Any?): Boolean {
            return other is Mnemonic
                    && words.toTypedArray().contentEquals(other.words.toTypedArray())
                    && passphrase == other.passphrase
        }

        override fun hashCode(): Int {
            return words.toTypedArray().contentHashCode() + passphrase.hashCode()
        }
    }

    // Monero legacy 25-word (Electrum-style) mnemonic. Unlike Mnemonic it encodes a raw
    // ed25519 spend key, so no other blockchain can be derived from it; the passphrase is
    // wallet2's seed offset, not a BIP39 passphrase.
    @Serializable
    data class MoneroMnemonic(val words: List<String>, val passphrase: String) : AccountType() {
        override fun equals(other: Any?): Boolean {
            return other is MoneroMnemonic
                    && words.toTypedArray().contentEquals(other.words.toTypedArray())
                    && passphrase == other.passphrase
        }

        override fun hashCode(): Int {
            return words.toTypedArray().contentHashCode() + passphrase.hashCode()
        }
    }

    @Serializable
    data class StellarSecretKey(val key: String) : AccountType() {
        override fun equals(other: Any?): Boolean {
            return other is StellarSecretKey && key == other.key
        }

        override fun hashCode(): Int {
            return key.hashCode()
        }
    }

    @Serializable
    data class EvmPrivateKey(@Serializable(with = BigIntegerSerializer::class) val key: BigInteger) : AccountType() {
        override fun equals(other: Any?): Boolean {
            return other is EvmPrivateKey && key == other.key
        }

        override fun hashCode(): Int {
            return key.hashCode()
        }
    }
    @Serializable
    data class TronPrivateKey(@Serializable(with = BigIntegerSerializer::class) val key: BigInteger) : AccountType() {
        override fun equals(other: Any?): Boolean {
            return other is TronPrivateKey && key == other.key
        }

        override fun hashCode(): Int {
            return key.hashCode()
        }
    }

    @Serializable
    data class Passkey(val credentialId: String) : AccountType() {
        override fun equals(other: Any?): Boolean {
            return other is Passkey && credentialId == other.credentialId
        }

        override fun hashCode(): Int {
            return credentialId.hashCode()
        }
    }

    @Serializable
    data class HdExtendedKey(val keySerialized: String) : AccountType() {
        val hdExtendedKey: HDExtendedKey
            get() = HDExtendedKey(keySerialized)

        override fun equals(other: Any?): Boolean {
            return other is HdExtendedKey && keySerialized.contentEquals(other.keySerialized)
        }

        override fun hashCode(): Int {
            return keySerialized.hashCode()
        }
    }

    enum class Derivation(val value: String) {
        bip44("bip44"),
        bip49("bip49"),
        bip84("bip84"),
        bip86("bip86");

        val recommended: String
            get() = when (this) {
                bip84 -> " " + Translator.getString(R.string.Restore_Bip_Recommended)
                else -> ""
            }

        val addressType: String
            get() = when (this) {
                bip44 -> "Legacy"
                bip49 -> "SegWit"
                bip84 -> "Native SegWit"
                bip86 -> "Taproot"
            }

        val rawName: String
            get() = when (this) {
                bip44 -> "BIP 44"
                bip49 -> "BIP 49"
                bip84 -> "BIP 84"
                bip86 -> "BIP 86"
            }

        val purpose: HDWallet.Purpose
            get() = when (this) {
                bip44 -> HDWallet.Purpose.BIP44
                bip49 -> HDWallet.Purpose.BIP49
                bip84 -> HDWallet.Purpose.BIP84
                bip86 -> HDWallet.Purpose.BIP86
            }

        val order: Int
            get() = when (this) {
                bip84 -> 0
                bip86 -> 1
                bip49 -> 2
                bip44 -> 3
            }

        companion object {
            val default = bip84
            private val map = values().associateBy(Derivation::value)

            fun fromString(value: String?): Derivation? = map[value]
        }
    }

    val description: String
        get() = when (this) {
            is Mnemonic -> {
                val count = words.size

                if (passphrase.isNotBlank()) {
                    Translator.getString(R.string.ManageAccount_NWordsWithPassphrase, count)
                } else {
                    Translator.getString(R.string.ManageAccount_NWords, count)
                }
            }
            is MoneroMnemonic -> {
                if (passphrase.isNotBlank()) {
                    Translator.getString(R.string.ManageAccount_NWordsWithPassphrase, words.size)
                } else {
                    Translator.getString(R.string.ManageAccount_NWords, words.size)
                }
            }
            is BitcoinAddress -> "BTC Address"
            is EvmAddress -> "EVM Address"
            is SolanaAddress -> "Solana Address"
            is TronAddress -> "Tron Address"
            is TonAddress -> "Ton Address"
            is StellarAddress -> "Stellar Address"
            is XrpAddress -> "XRP Address"
            is NearAddress -> "NEAR Account"
            is ThorchainAddress -> "THORChain Address"
            is MayachainAddress -> "Maya Address"
            is EvmPrivateKey -> "EVM Private Key"
            is TronPrivateKey -> "TRON Private Key"
            is Passkey -> "Passkey"
            is StellarSecretKey -> "Stellar Secret Key"
            is MoneroWatchAccount -> "Monero Watch Wallet"
            is ZcashViewingKey -> "Zcash Viewing Key"
            is HdExtendedKey -> {
                when (this.hdExtendedKey.derivedType) {
                    HDExtendedKey.DerivedType.Master -> "BIP32 Root Key"
                    HDExtendedKey.DerivedType.Account -> {
                        if (hdExtendedKey.isPublic) {
                            "Account xPubKey"
                        } else {
                            "Account xPrivKey"
                        }
                    }
                    else -> ""
                }
            }
        }

    val supportedDerivations: List<Derivation>
        get() = when (this) {
            is Mnemonic -> {
                listOf(Derivation.bip44, Derivation.bip49, Derivation.bip84, Derivation.bip86)
            }
            is HdExtendedKey -> {
                hdExtendedKey.purposes.map { it.derivation }
            }
            else -> emptyList()
        }

    val hideZeroBalances: Boolean
        get() = false

    val detailedDescription: String
        get() = watchTypeName
            ?.let { Translator.getString(R.string.WatchWallet_Typed, it) }
            ?: description

    private val watchTypeName: String?
        get() = when (this) {
            is EvmAddress -> "EVM"
            is SolanaAddress -> "Solana"
            is TronAddress -> "TRON"
            is TonAddress -> "TON"
            is StellarAddress -> "Stellar"
            is XrpAddress -> "XRP"
            is NearAddress -> "NEAR"
            is ThorchainAddress -> "THORChain"
            is MayachainAddress -> "Maya"
            // BitcoinAddress covers every UTXO chain, so the label comes from the address's own chain.
            is BitcoinAddress -> when (blockchainType) {
                BlockchainType.Bitcoin -> "BTC"
                BlockchainType.BitcoinCash -> "BCH"
                BlockchainType.ECash -> "XEC"
                BlockchainType.Litecoin -> "LTC"
                BlockchainType.Dash -> "DASH"
                else -> blockchainType.title
            }
            is MoneroWatchAccount -> "Monero"
            is ZcashViewingKey -> "Zcash"
            is HdExtendedKey -> if (hdExtendedKey.isPublic) "HD" else null
            else -> null
        }

    val canAddTokens: Boolean
        get() = when (this) {
            is Mnemonic, is EvmPrivateKey -> true
            else -> false
        }

    val supportsWalletConnect: Boolean
        get() = when (this) {
            is Mnemonic, is EvmPrivateKey -> true
            else -> false
        }

    val isWatchAccountType: Boolean
        get() = when (this) {
            is EvmAddress -> true
            is SolanaAddress -> true
            is TronAddress -> true
            is TonAddress -> true
            is StellarAddress -> true
            is XrpAddress -> true
            is NearAddress -> true
            is ThorchainAddress -> true
            is MayachainAddress -> true
            is BitcoinAddress -> true
            is HdExtendedKey -> hdExtendedKey.isPublic
            is MoneroWatchAccount -> true
            is ZcashViewingKey -> true
            else -> false
        }

    val watchAccountAddress: String?
        get() = when (this) {
            is EvmAddress -> address
            is SolanaAddress -> address
            is TronAddress -> address
            is TonAddress -> address
            is StellarAddress -> address
            is XrpAddress -> address
            is NearAddress -> address
            is ThorchainAddress -> address
            is MayachainAddress -> address
            is BitcoinAddress -> address
            is HdExtendedKey -> keySerialized
            is MoneroWatchAccount -> address
            is ZcashViewingKey -> ufvk
            else -> null
        }

}

val HDWallet.Purpose.derivation: AccountType.Derivation
    get() = when (this) {
        HDWallet.Purpose.BIP44 -> AccountType.Derivation.bip44
        HDWallet.Purpose.BIP49 -> AccountType.Derivation.bip49
        HDWallet.Purpose.BIP84 -> AccountType.Derivation.bip84
        HDWallet.Purpose.BIP86 -> AccountType.Derivation.bip86
    }

val HDWallet.Purpose.tokenTypeDerivation: TokenType.Derivation
    get() = when (this) {
        HDWallet.Purpose.BIP44 -> TokenType.Derivation.Bip44
        HDWallet.Purpose.BIP49 -> TokenType.Derivation.Bip49
        HDWallet.Purpose.BIP84 -> TokenType.Derivation.Bip84
        HDWallet.Purpose.BIP86 -> TokenType.Derivation.Bip86
    }

@Serializable
enum class AccountOrigin(val value: String) {
    Created("Created"),
    Restored("Restored");
}

fun String.normalizeNFKD(): String = Normalizer.normalize(this, Normalizer.Form.NFKD)
