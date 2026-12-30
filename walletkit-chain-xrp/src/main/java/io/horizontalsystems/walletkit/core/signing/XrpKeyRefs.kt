package io.horizontalsystems.walletkit.core.signing

import io.horizontalsystems.walletkit.entities.AccountType

object XrpKeyRefs {
    private const val PURPOSE = 44
    private const val COIN_TYPE = 144

    /** m/44'/144'/0'/0/0, the BIP32 key Ledger, Trust Wallet and Xaman use for a mnemonic too. */
    val key = KeyRef.derived(
        SigningCurve.Secp256k1,
        listOf(KeyRef.hardened(PURPOSE), KeyRef.hardened(COIN_TYPE), KeyRef.hardened(0), 0, 0),
    )
}

/** The key the account signs with on the XRP Ledger, `null` for an account that has none. */
fun AccountType.xrpSigningKey(): KeyRef? = when (this) {
    is AccountType.Mnemonic -> XrpKeyRefs.key
    else -> null
}
