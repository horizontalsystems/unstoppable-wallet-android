package io.horizontalsystems.walletkit.modules.main

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

class WhatsNewTriggerTest {

    private val isLocked = MutableStateFlow(true)
    private var changeLogPending = true
    private var shownCount = 0

    // One entry per wait the trigger started. A test ends a wait by completing its entry,
    // which stands for the two seconds passing.
    private val waits = mutableListOf<CompletableDeferred<Unit>>()

    // Unconfined: the trigger reacts synchronously, so the outcome can be asserted right
    // after the lock state changes or a wait ends.
    private val scope = CoroutineScope(Dispatchers.Unconfined)

    private fun createTrigger() = WhatsNewTrigger(
        isLockedFlow = isLocked,
        shouldShowChangeLog = { changeLogPending },
        scope = scope,
        waitBeforeShow = {
            val wait = CompletableDeferred<Unit>()
            waits.add(wait)
            wait.await()
        },
        onShow = { shownCount++ },
    )

    @After
    fun tearDown() {
        scope.cancel()
    }

    @Test
    fun `not shown while the app is locked`() {
        val trigger = createTrigger()
        trigger.check()

        assertEquals(0, waits.size)
        assertEquals(0, shownCount)
    }

    @Test
    fun `shown after the wait when the app is unlocked after a locked start`() {
        val trigger = createTrigger()
        trigger.check()

        isLocked.value = false
        assertEquals(0, shownCount)

        waits.single().complete(Unit)
        assertEquals(1, shownCount)
    }

    @Test
    fun `shown on start when the app has no lock`() {
        isLocked.value = false

        createTrigger()
        waits.single().complete(Unit)

        assertEquals(1, shownCount)
    }

    @Test
    fun `not shown when there is no new version`() {
        changeLogPending = false
        val trigger = createTrigger()

        isLocked.value = false
        trigger.check()

        assertEquals(0, waits.size)
        assertEquals(0, shownCount)
    }

    @Test
    fun `shown once when the unlock and a resume both ask within the wait`() {
        val trigger = createTrigger()

        isLocked.value = false
        trigger.check()

        waits.single().complete(Unit)
        assertEquals(1, shownCount)
    }

    @Test
    fun `offered again after the next unlock while the notes are not read`() {
        isLocked.value = false
        createTrigger()
        waits.single().complete(Unit)

        // The offer was lost, for example behind a keypad that was dismissed.
        isLocked.value = true
        isLocked.value = false
        waits[1].complete(Unit)

        assertEquals(2, shownCount)
    }

    @Test
    fun `not offered again once the notes are read`() {
        isLocked.value = false
        val trigger = createTrigger()
        waits.single().complete(Unit)

        changeLogPending = false
        isLocked.value = true
        isLocked.value = false
        trigger.check()

        assertEquals(1, waits.size)
        assertEquals(1, shownCount)
    }

    @Test
    fun `not shown when the notes were read during the wait`() {
        createTrigger()
        isLocked.value = false

        changeLogPending = false
        waits.single().complete(Unit)

        assertEquals(0, shownCount)
    }

    @Test
    fun `wait starts anew when the app locks and unlocks within it`() {
        createTrigger()

        isLocked.value = false
        isLocked.value = true
        isLocked.value = false
        assertEquals(2, waits.size)

        // The first wait ended with the lock: its two seconds passing shows nothing.
        waits[0].complete(Unit)
        assertEquals(0, shownCount)

        waits[1].complete(Unit)
        assertEquals(1, shownCount)
    }

    @Test
    fun `not shown when the app stays locked after locking within the wait`() {
        createTrigger()

        isLocked.value = false
        isLocked.value = true
        waits.single().complete(Unit)

        assertEquals(0, shownCount)
    }
}
