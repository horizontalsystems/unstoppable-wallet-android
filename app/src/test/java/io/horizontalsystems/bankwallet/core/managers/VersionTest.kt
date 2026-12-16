package io.horizontalsystems.bankwallet.core.managers

import io.horizontalsystems.walletkit.core.managers.Version
import junit.framework.TestCase
import org.junit.Assert
import org.junit.Test

class VersionTest : TestCase(){

    //0 is equal
    //-1 is less
    //1 is greater

    @Test
    fun testVersionCompare() {
        compare("1.0.0", "0.21.1", 1)
        compare("0.33.0", "1.2.1", -1)
        compare("0.21.0", "0.21.1", 0)
        compare("0.22.0", "1.21.1", -1)
        compare("0.22.0", "0.21.1", 1)
        compare("0.22", "0.21.1", 1)
        compare("0.22", "0.21", 1)
        compare("1", "0.0.1", 1)
    }

    @Test
    fun testVersionForUrl(){
        Assert.assertEquals("1.0", Version("1.0").versionForUrl)
        Assert.assertEquals("1.0", Version("1.0.1").versionForUrl)
        Assert.assertEquals("1.1", Version("1.1").versionForUrl)
        Assert.assertEquals("1.22", Version("1.22.3").versionForUrl)
        Assert.assertEquals("1.0", Version("1.0.0").versionForUrl)
        Assert.assertEquals("1.0", Version("1").versionForUrl)
        Assert.assertEquals("0.22", Version("0.22.5.3").versionForUrl)
    }

    @Test
    fun testUpdateToTwoPartVersion() {
        compare("1.0", "0.54.0", 1)
        compare("1.0", "0.53.3", 1)
        compare("1.0.1", "1.0", 0)
        compare("1.1", "1.0.1", 1)
    }

    private fun compare(version1: String, version2: String, expected: Int) {
        Assert.assertEquals(expected, Version(version1).compareTo(Version(version2)))
    }
}
