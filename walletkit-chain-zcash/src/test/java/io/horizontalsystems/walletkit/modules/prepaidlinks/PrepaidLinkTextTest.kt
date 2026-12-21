package io.horizontalsystems.walletkit.modules.prepaidlinks

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PrepaidLinkTextTest {

    @Test
    fun encode_keepsOnlyAsciiLettersAndDigits() {
        assertEquals("Happy%20birthday%2C%20Ana%2E%20%F0%9F%8E%82", PrepaidLinkText.encode("Happy birthday, Ana. 🎂"))
    }

    @Test
    fun decode_readsBackWhatEncodeWrote() {
        val text = "Ünïcode + symbols: 50% off! 新年快乐"
        assertEquals(text, PrepaidLinkText.decode(PrepaidLinkText.encode(text)))
    }

    @Test
    fun decode_keepsALiteralPlus() {
        assertEquals("a+b", PrepaidLinkText.decode("a+b"))
    }

    @Test
    fun decode_rejectsBrokenEscapes() {
        assertNull(PrepaidLinkText.decode("abc%2"))
    }

    @Test
    fun forDisplay_dropsHiddenAndReorderingCharacters() {
        assertEquals("pay u1abc", PrepaidLinkText.forDisplay("\u202Epay u1\u200Babc\u2066\u061C"))
    }

    @Test
    fun forDisplay_turnsControlCharactersIntoSingleSpaces() {
        assertEquals("Hi Ana", PrepaidLinkText.forDisplay("Hi\n\n\tAna"))
    }

    @Test
    fun forDisplay_trimsAndCaps() {
        val shown = PrepaidLinkText.forDisplay("  " + "x".repeat(500) + "  ")!!
        assertEquals(PrepaidLinkText.MAX_LENGTH, shown.length)
        assertTrue(shown.all { it == 'x' })
    }

    @Test
    fun forDisplay_doesNotSplitAnEmojiAtTheCap() {
        val shown = PrepaidLinkText.forDisplay("x".repeat(PrepaidLinkText.MAX_LENGTH - 1) + "🎂")!!
        assertTrue(shown.none { it.isHighSurrogate() || it.isLowSurrogate() })
    }

    @Test
    fun forDisplay_ofOnlyInvisibleText_isNull() {
        assertNull(PrepaidLinkText.forDisplay(" \u202E\n "))
    }

    @Test
    fun fits_countsTheEncodedLength() {
        assertTrue(PrepaidLinkText.fits("a".repeat(PrepaidLinkText.MAX_ENCODED_LENGTH)))
        assertTrue(!PrepaidLinkText.fits("a".repeat(PrepaidLinkText.MAX_ENCODED_LENGTH + 1)))
        // Each Cyrillic letter is two UTF-8 bytes, so six encoded characters.
        assertTrue(PrepaidLinkText.fits("\u0436".repeat(PrepaidLinkText.MAX_ENCODED_LENGTH / 6)))
        assertTrue(!PrepaidLinkText.fits("\u0436".repeat(PrepaidLinkText.MAX_ENCODED_LENGTH / 6 + 1)))
    }
}
