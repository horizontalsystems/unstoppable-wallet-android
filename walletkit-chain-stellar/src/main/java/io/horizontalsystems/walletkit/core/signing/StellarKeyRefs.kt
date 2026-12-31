package io.horizontalsystems.walletkit.core.signing

import io.horizontalsystems.walletkit.entities.AccountType

object StellarKeyRefs {
    private const val PURPOSE = 44
    private const val COIN_TYPE = 148

    /**
     * m/44'/148'/0' (SEP-5), a SLIP-10 ed25519 key. It is derived from the seed of the words as
     * they are stored: the standard BIP39 seed would change the address of an account whose
     * words or passphrase are not normalized.
     */
    val mnemonicKey = KeyRef.derived(SigningCurve.Ed25519, listOf(PURPOSE, COIN_TYPE, 0).map { KeyRef.hardened(it) })

    /** The key of an account that stores a Stellar secret key. */
    val secretKey = KeyRef(SigningCurve.Ed25519, KeyRef.Source.AccountKey)
}

/** The key the account signs with on Stellar, `null` for an account that has none. */
fun AccountType.stellarSigningKey(): KeyRef? = when (this) {
    is AccountType.Mnemonic -> StellarKeyRefs.mnemonicKey
    is AccountType.StellarSecretKey -> StellarKeyRefs.secretKey
    else -> null
}
