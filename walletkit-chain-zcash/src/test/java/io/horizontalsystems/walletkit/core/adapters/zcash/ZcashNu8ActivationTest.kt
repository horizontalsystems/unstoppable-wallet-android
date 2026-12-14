package io.horizontalsystems.walletkit.core.adapters.zcash

import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

private const val NU7 = 0x77190ad9L
private const val NU8 = 0x42e13092L
private const val HOST_A = "zec.rocks"
private const val HOST_B = "us.zec.stardust.rest"

class ZcashNu8PolicyTest {

    private val hosts = listOf(HOST_A, HOST_B)

    private fun sample(
        host: String,
        tip: Long,
        branch: Long? = NU7,
        upgradeName: String = "",
        upgradeHeight: Long = 0,
        chainName: String = "main",
    ) = ZcashNu8Sample(host, chainName, tip, branch, upgradeName, upgradeHeight)

    private fun decide(
        samples: List<ZcashNu8Sample>,
        stored: Long? = null,
        localBranchAt: (Long) -> Long? = { NU7 },
    ) = ZcashNu8Policy.decide(samples, hosts, "main", stored, localBranchAt)

    @Test
    fun `an upgrade both servers announce at the same height is stored`() {
        val samples = listOf(
            sample(HOST_A, tip = 3_800_000, upgradeName = "NU8", upgradeHeight = 3_800_100),
            sample(HOST_B, tip = 3_800_002, upgradeName = "NU8", upgradeHeight = 3_800_100),
        )

        assertEquals(ZcashNu8Decision.Store(3_800_100), decide(samples))
        // a different height known so far is replaced
        assertEquals(ZcashNu8Decision.Store(3_800_100), decide(samples, stored = 3_800_500))
        // the same one is left alone
        assertEquals(ZcashNu8Decision.Keep, decide(samples, stored = 3_800_100))
    }

    @Test
    fun `servers that disagree change nothing`() {
        val differentHeights = listOf(
            sample(HOST_A, tip = 3_800_000, upgradeName = "NU8", upgradeHeight = 3_800_100),
            sample(HOST_B, tip = 3_800_002, upgradeName = "NU8", upgradeHeight = 3_800_200),
        )
        val differentNames = listOf(
            sample(HOST_A, tip = 3_800_000, upgradeName = "NU8", upgradeHeight = 3_800_100),
            sample(HOST_B, tip = 3_800_002, upgradeName = "NU9", upgradeHeight = 3_800_100),
        )

        assertEquals(ZcashNu8Decision.Keep, decide(differentHeights, stored = 3_800_300))
        assertEquals(ZcashNu8Decision.Keep, decide(differentNames, stored = 3_800_300))
    }

    @Test
    fun `one server alone, or one of another chain, changes nothing`() {
        val one = listOf(sample(HOST_A, tip = 3_800_000, upgradeName = "NU8", upgradeHeight = 3_800_100))
        val otherChain = one + sample(
            HOST_B, tip = 3_800_002, upgradeName = "NU8", upgradeHeight = 3_800_100, chainName = "test"
        )
        val unknownHost = one + sample(
            "eu.zec.rocks", tip = 3_800_002, upgradeName = "NU8", upgradeHeight = 3_800_100
        )

        assertEquals(ZcashNu8Decision.Keep, decide(one, stored = 3_800_300))
        assertEquals(ZcashNu8Decision.Keep, decide(otherChain, stored = 3_800_300))
        assertEquals(ZcashNu8Decision.Keep, decide(unknownHost, stored = 3_800_300))
        assertEquals(ZcashNu8Decision.Keep, decide(emptyList(), stored = 3_800_300))
    }

    @Test
    fun `no announcement before the stored height keeps it`() {
        val samples = listOf(sample(HOST_A, tip = 3_800_000), sample(HOST_B, tip = 3_800_002))

        assertEquals(ZcashNu8Decision.Keep, decide(samples, stored = 3_800_100))
        assertEquals(ZcashNu8Decision.Keep, decide(samples, stored = null))
    }

    @Test
    fun `a height that is not a block height is no announcement`() {
        fun announced(height: Long) = listOf(
            sample(HOST_A, tip = 3_800_000, upgradeName = "NU8", upgradeHeight = height),
            sample(HOST_B, tip = 3_800_002, upgradeName = "NU8", upgradeHeight = height),
        )

        // the upper half of an unsigned 64-bit field reads as negative
        assertEquals(ZcashNu8Decision.Keep, decide(announced(-1)))
        assertEquals(ZcashNu8Decision.Keep, decide(announced(0)))
        assertEquals(ZcashNu8Decision.Keep, decide(announced(0xFFFF_FFFFL)))
        // at or below the tip it is not pending
        assertEquals(ZcashNu8Decision.Keep, decide(announced(3_800_000)))
    }

    @Test
    fun `servers on NU8 give the lower tip to a wallet still on NU7`() {
        val samples = listOf(
            sample(HOST_A, tip = 3_800_002, branch = NU8),
            sample(HOST_B, tip = 3_800_000, branch = NU8),
        )

        assertEquals(ZcashNu8Decision.Store(3_800_000), decide(samples))
        // a wallet already on NU8 there has nothing to learn
        assertEquals(ZcashNu8Decision.Keep, decide(samples, stored = 3_799_000, localBranchAt = { NU8 }))
    }

    @Test
    fun `one server on NU8 is not enough`() {
        val samples = listOf(
            sample(HOST_A, tip = 3_800_002, branch = NU8),
            sample(HOST_B, tip = 3_800_000, branch = NU7),
        )

        assertEquals(ZcashNu8Decision.Keep, decide(samples))
        assertEquals(ZcashNu8Decision.Keep, decide(samples, stored = 3_799_000))
    }

    @Test
    fun `a stored height both servers passed on NU7 is dropped`() {
        val samples = listOf(sample(HOST_A, tip = 3_800_000), sample(HOST_B, tip = 3_800_002))

        assertEquals(ZcashNu8Decision.Clear, decide(samples, stored = 3_799_000))
        assertEquals(ZcashNu8Decision.Clear, decide(samples, stored = 3_800_000))
        // the lower tip has not reached it yet
        assertEquals(ZcashNu8Decision.Keep, decide(samples, stored = 3_800_001))
    }

    @Test
    fun `a branch id that cannot be read drops nothing`() {
        val samples = listOf(sample(HOST_A, tip = 3_800_000, branch = null), sample(HOST_B, tip = 3_800_002))

        assertEquals(ZcashNu8Decision.Keep, decide(samples, stored = 3_799_000))
    }

    @Test
    fun `the upgrade after NU8 is not taken for NU8`() {
        // NU8 is active at a stored height the chain has passed; the fields now name the next upgrade
        val samples = listOf(
            sample(HOST_A, tip = 3_800_000, branch = NU8, upgradeName = "NU9", upgradeHeight = 4_000_000),
            sample(HOST_B, tip = 3_800_002, branch = NU8, upgradeName = "NU9", upgradeHeight = 4_000_000),
        )

        assertEquals(ZcashNu8Decision.Keep, decide(samples, stored = 3_685_000, localBranchAt = { NU8 }))
    }

    @Test
    fun `the upgrade after NU8 is not taken for NU8 by a wallet without a height`() {
        // An earlier height was dropped; the servers are on NU8 by now and announce the next upgrade
        val samples = listOf(
            sample(HOST_A, tip = 3_800_000, branch = NU8, upgradeName = "NU9", upgradeHeight = 4_000_000),
            sample(HOST_B, tip = 3_800_002, branch = NU8, upgradeName = "NU9", upgradeHeight = 4_000_000),
        )

        assertEquals(ZcashNu8Decision.Store(3_800_000), decide(samples, stored = null, localBranchAt = { NU7 }))
        assertEquals(ZcashNu8Decision.Keep, decide(samples, stored = null, localBranchAt = { NU8 }))
    }

    @Test
    fun `a branch id is read with or without its prefix`() {
        fun branch(text: String) = ZcashNu8Activation.sample(HOST_A, "main", 1, text, "", 0).branchId

        assertEquals(NU8, branch("42e13092"))
        assertEquals(NU8, branch("0x42E13092"))
        assertEquals(NU7, branch(" 77190ad9 "))
        assertNull(branch(""))
        assertNull(branch("nu8"))
    }
}

class ZcashNu8ActivationManagerTest {

    private class FakeBridge(var compiled: Long? = null, var refuses: Boolean = false) : ZcashNu8Bridge {
        var override: Long? = null
        var prepared = false

        override suspend fun prepare() {
            prepared = true
        }

        override fun set(height: Long): Boolean {
            check(prepared) { "the core is not loaded" }
            if (refuses || height <= 0) return false
            override = height
            return true
        }

        override fun clear() {
            override = null
        }

        override fun compiledHeight(): Long? = compiled

        override fun branchAt(height: Long): Long? {
            val activation = override ?: compiled
            return if (activation != null && height >= activation) NU8 else NU7
        }
    }

    private class Fixture(
        var stored: Long? = null,
        val bridge: FakeBridge = FakeBridge(),
        var samples: List<ZcashNu8Sample> = emptyList(),
    ) {
        var fetches = 0

        // A new manager is a new process: the Rust core starts without an override.
        fun manager() = ZcashNu8ActivationManager(
            bridge = bridge,
            storedHeight = { stored },
            storeHeight = { stored = it },
            fetchSamples = { fetches++; samples },
        )
    }

    private fun servers(
        tip: Long,
        branch: Long = NU7,
        upgradeName: String = "",
        upgradeHeight: Long = 0,
    ) = listOf(HOST_A, HOST_B).map { ZcashNu8Sample(it, "main", tip, branch, upgradeName, upgradeHeight) }

    @Test
    fun `a new install signs for NU8 from the ZIP 280 height`() = runBlocking {
        val fixture = Fixture()
        val manager = fixture.manager()

        manager.ensureApplied()

        assertEquals(3_685_000L, fixture.bridge.override)
        assertNull(fixture.stored)
        // the next block after 3,684,998 is still NU7; after 3,684,999 it is the activation block
        assertFalse(manager.isActiveAfter(3_684_998))
        assertTrue(manager.isActiveAfter(3_684_999))
    }

    @Test
    fun `a stored height replaces the ZIP 280 one`() = runBlocking {
        val fixture = Fixture(stored = 3_700_000)

        fixture.manager().ensureApplied()

        assertEquals(3_700_000L, fixture.bridge.override)
    }

    @Test
    fun `a height compiled into the SDK wins over everything`() = runBlocking {
        val fixture = Fixture(stored = 3_700_000, bridge = FakeBridge(compiled = 3_685_000))
        fixture.samples = servers(tip = 3_600_000, upgradeName = "NU8", upgradeHeight = 3_690_000)
        val manager = fixture.manager()

        manager.ensureApplied()
        assertFalse(manager.refresh())

        assertNull(fixture.bridge.override)
        assertEquals(0, fixture.fetches)
        assertTrue(manager.isActiveAfter(3_684_999))
    }

    @Test
    fun `servers announcing another height move the wallet to it`() = runBlocking {
        val fixture = Fixture()
        fixture.samples = servers(tip = 3_680_000, upgradeName = "NU8", upgradeHeight = 3_690_000)
        val manager = fixture.manager()

        assertTrue(manager.refresh())

        assertEquals(3_690_000L, fixture.bridge.override)
        assertEquals(3_690_000L, fixture.stored)
        assertFalse(manager.isActiveAfter(3_685_000))
        // asked again, the same answer changes nothing
        assertFalse(manager.refresh())
    }

    @Test
    fun `servers confirming the ZIP 280 height store nothing`() = runBlocking {
        val fixture = Fixture()
        fixture.samples = servers(tip = 3_680_000, upgradeName = "NU8", upgradeHeight = 3_685_000)

        assertFalse(fixture.manager().refresh())

        assertNull(fixture.stored)
        assertEquals(3_685_000L, fixture.bridge.override)
    }

    @Test
    fun `servers that do not answer leave the ZIP 280 height in force`() = runBlocking {
        val fixture = Fixture()

        assertFalse(fixture.manager().refresh())

        assertEquals(3_685_000L, fixture.bridge.override)
        assertNull(fixture.stored)
    }

    @Test
    fun `a height the servers passed on NU7 is dropped and not brought back`() = runBlocking {
        val fixture = Fixture()
        fixture.samples = servers(tip = 3_685_010, branch = NU7)
        val manager = fixture.manager()

        assertTrue(manager.refresh())

        assertNull(fixture.bridge.override)
        assertEquals(0L, fixture.stored)
        assertFalse(manager.isActiveAfter(3_685_010))

        // after a restart the ZIP 280 height does not come back
        val restarted = fixture.manager()
        restarted.ensureApplied()
        assertNull(fixture.bridge.override)

        // and once the servers are on NU8 the wallet follows them
        fixture.samples = servers(tip = 3_690_000, branch = NU8)
        assertTrue(restarted.refresh())
        assertEquals(3_690_000L, fixture.bridge.override)
        assertEquals(3_690_000L, fixture.stored)
        assertTrue(restarted.isActiveAfter(3_690_000))
    }

    @Test
    fun `the check goes on after the wallet passed a height the servers did not confirm`() = runBlocking {
        // The servers do not answer while the chain passes the ZIP 280 height
        val fixture = Fixture()
        val manager = fixture.manager()
        val checking = launch { manager.keepCurrent(interval = 5.milliseconds) }

        withTimeout(5.seconds) { while (fixture.fetches < 2) delay(5.milliseconds) }
        assertTrue(manager.isActiveAfter(3_685_010))

        // They answer later, still on NU7: the height is dropped after all
        fixture.samples = servers(tip = 3_685_010, branch = NU7)
        withTimeout(5.seconds) { while (fixture.stored != 0L) delay(5.milliseconds) }
        assertFalse(manager.isActiveAfter(3_685_010))

        checking.cancelAndJoin()
    }

    @Test
    fun `the check ends when the SDK has the height itself`() = runBlocking {
        val fixture = Fixture(bridge = FakeBridge(compiled = 3_685_000))

        withTimeout(5.seconds) { fixture.manager().keepCurrent(interval = 5.milliseconds) }

        assertEquals(0, fixture.fetches)
    }

    @Test
    fun `a height the SDK refuses is not stored`() = runBlocking {
        val fixture = Fixture(bridge = FakeBridge(refuses = true))
        fixture.samples = servers(tip = 3_680_000, upgradeName = "NU8", upgradeHeight = 3_690_000)

        assertFalse(fixture.manager().refresh())

        assertNull(fixture.stored)
        assertNull(fixture.bridge.override)
    }

    @Test
    fun `the height is applied once per process`() = runBlocking {
        val fixture = Fixture()
        val manager = fixture.manager()

        manager.ensureApplied()
        fixture.bridge.override = 3_690_000 // what a later refresh put there
        manager.ensureApplied()

        assertEquals(3_690_000L, fixture.bridge.override)
    }
}
