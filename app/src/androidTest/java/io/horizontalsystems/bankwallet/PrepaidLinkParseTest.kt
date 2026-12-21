package io.horizontalsystems.bankwallet

import androidx.test.ext.junit.runners.AndroidJUnit4
import cash.z.ecc.android.sdk.model.GiftCard
import cash.z.ecc.android.sdk.model.ZcashNetwork
import io.horizontalsystems.walletkit.modules.prepaidlinks.PrepaidLinkBuilder
import io.horizontalsystems.walletkit.modules.prepaidlinks.PrepaidLinkCode
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** The Zcash SDK's link parser, through the real native library, reads the link a code turns into. */
@RunWith(AndroidJUnit4::class)
class PrepaidLinkParseTest {

    // A fixed test pattern, never funded.
    private val secret = ByteArray(PrepaidLinkBuilder.SECRET_BYTES) { (it * 7 + 1).toByte() }

    @Test
    fun theSdkParsesTheLinkOfACode() = runBlocking {
        // ASCII, and multi-byte UTF-8 (Cyrillic, an emoji, Chinese) in percent escapes.
        listOf("Happy birthday, Ana.", "Ана 🎂 新年").forEach { message ->
            val code = PrepaidLinkCode.fromLink(PrepaidLinkBuilder.build(secret, HEIGHT, null, message))!!
            val card = GiftCard.parse(PrepaidLinkCode.toLink(code)!!)
            try {
                assertEquals(ZcashNetwork.Mainnet, card.network)
                assertEquals(message, card.description)
            } finally {
                card.wipe()
            }
        }
    }

    private companion object {
        const val HEIGHT = 3_000_000L
    }
}
