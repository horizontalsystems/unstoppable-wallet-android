package io.horizontalsystems.walletkit.core.signing

import io.horizontalsystems.walletkit.entities.Account

/**
 * Signs in software with a secret read for each call. It keeps no secret and no derived key,
 * so its calls are independent and may run concurrently.
 *
 * @param storedPublicKey the public key the app holds for a key of the account, which the
 * signing key must match; `null` when there is none. A failed read fails the signing.
 * @param storeServedPublicKeys gets the account id and the keys of a background request that
 * was parked and served later.
 */
internal class SoftwareAccountSigner(
    private val accountId: String,
    private val secretReader: SecretReader,
    private val storedPublicKey: (String, KeyRef) -> ByteArray?,
    private val storeServedPublicKeys: (String, List<PublicKeyRequest>, List<ByteArray>) -> Unit,
) : IAccountSigner {

    override val capabilities: SignerCapabilities
        get() = SignerCapabilities(requiresUserInteraction = secretReader.requiresUserInteraction)

    override suspend fun publicKeys(
        requests: List<PublicKeyRequest>,
        context: SigningContext,
        initiation: SecretInitiation,
    ): List<ByteArray> {
        validate(context)
        if (requests.isEmpty()) return emptyList()

        return secretReader.withSecret(
            accountId = accountId,
            purpose = SecretPurpose.PublicKeys(requests),
            initiation = initiation,
            onServedLater = { storeServedPublicKeys(accountId, requests, it) },
        ) { secret ->
            val deriver = SoftwareKeyDeriver(secret)
            requests.map { deriver.publicKey(it) }
        }
    }

    override suspend fun sign(requests: List<SigningRequest>, context: SigningContext): List<ByteArray> {
        validate(context)
        if (requests.isEmpty()) return emptyList()

        val storedPublicKeys = requests.map { it.key }.distinct().associateWith { storedPublicKey(accountId, it) }

        return secretReader.withSecret(accountId, SecretPurpose.Sign(context), SecretInitiation.User) { secret ->
            SoftwareKeyDeriver(secret).sign(requests, storedPublicKeys)
        }
    }

    private fun validate(context: SigningContext) {
        if (context.accountId != accountId) throw AccountSignerError.AccountMismatch()
    }
}

/** The place where the secret source of an account is chosen. Today every account with a secret has the Keystore one. */
internal class SignerProvider(
    private val secretReader: SecretReader,
    private val publicKeyManager: AccountPublicKeyManager,
) : ISignerProvider {

    override fun signer(account: Account): IAccountSigner? {
        if (!account.hasSecret) return null

        return SoftwareAccountSigner(
            accountId = account.id,
            secretReader = secretReader,
            storedPublicKey = publicKeyManager::storedPublicKey,
            storeServedPublicKeys = publicKeyManager::store,
        )
    }
}
