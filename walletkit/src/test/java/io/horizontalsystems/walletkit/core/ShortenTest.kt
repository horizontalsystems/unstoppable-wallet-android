package io.horizontalsystems.walletkit.core

import org.junit.Assert.assertEquals
import org.junit.Test

class ShortenTest {

    @Test
    fun keepsFirstAndLastSixCharacters() {
        assertEquals("0x9522…4bafe5", "0x95222290dd7278aa3ddd389cc1e1d165cc4bafe5".shorten())
        assertEquals("bc1qxy…hx0wlh", "bc1qxy2kgdygjrsqtzq2n0yrf2493p83kkfjhx0wlh".shorten())
        assertEquals("123456…abcdef", "1234567890abcdef".shorten())
    }

    @Test
    fun keepsTheSchemeBeforeAColonWhole() {
        assertEquals(
            "bitcoincash:qpm2qs…2gdx6a",
            "bitcoincash:qpm2qsznhks23z7629mms6s4cwef74vcwvy22gdx6a".shorten()
        )
        assertEquals(
            "ecash:qpm2qs…7rkuu2",
            "ecash:qpm2qsznhks23z7629mms6s4cwef74vcwva87rkuu2".shorten()
        )
    }

    @Test
    fun leavesAShortValueAsItIs() {
        assertEquals("123456abcdef", "123456abcdef".shorten())
        assertEquals("ecash:123456abcdef", "ecash:123456abcdef".shorten())
        assertEquals("", "".shorten())
    }

    @Test
    fun cutsAValueOneCharacterOverTheLimit() {
        assertEquals("123456…bcdefg", "123456abcdefg".shorten())
    }
}
