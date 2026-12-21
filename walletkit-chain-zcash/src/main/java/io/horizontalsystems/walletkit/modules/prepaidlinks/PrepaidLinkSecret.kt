package io.horizontalsystems.walletkit.modules.prepaidlinks

import java.security.SecureRandom

/** A prepaid link's 32-byte ZIP 324 secret; [wipe] zeroes it after use. */
internal class PrepaidLinkSecret(val bytes: ByteArray) {

    init {
        require(bytes.size == PrepaidLinkBuilder.SECRET_BYTES)
    }

    fun wipe() = bytes.fill(0)

    companion object {
        fun generate(): PrepaidLinkSecret =
            PrepaidLinkSecret(ByteArray(PrepaidLinkBuilder.SECRET_BYTES).also { SecureRandom().nextBytes(it) })
    }
}
