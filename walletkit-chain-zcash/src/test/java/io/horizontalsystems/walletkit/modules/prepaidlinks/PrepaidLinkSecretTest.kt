package io.horizontalsystems.walletkit.modules.prepaidlinks

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PrepaidLinkSecretTest {

    @Test
    fun generate_makesDifferentSecrets() {
        assertFalse(PrepaidLinkSecret.generate().bytes.contentEquals(PrepaidLinkSecret.generate().bytes))
    }

    @Test
    fun wipe_zeroesTheSecret() {
        val secret = PrepaidLinkSecret.generate()
        secret.wipe()
        assertTrue(secret.bytes.all { it == 0.toByte() })
    }

    @Test(expected = IllegalArgumentException::class)
    fun aSecretOfAnotherSize_isRefused() {
        PrepaidLinkSecret(ByteArray(16))
    }
}
