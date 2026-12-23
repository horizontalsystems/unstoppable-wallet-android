package io.horizontalsystems.walletkit.modules.main

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * Offers the release notes of an updated app once the app is unlocked.
 *
 * The PIN keypad is drawn over the main screen, so entering the PIN resumes nothing. The lock
 * state is therefore watched here: a check made only when the main screen resumes finds a
 * locked app on start and is not repeated after the unlock.
 *
 * An offer is repeated for as long as the version asks for its notes, which ends only when
 * their page is closed. The main screen therefore reads the version again before it opens the
 * page: an offer made while the page is open finds the notes read by the time the main screen
 * is back.
 */
class WhatsNewTrigger(
    private val isLockedFlow: StateFlow<Boolean>,
    private val shouldShowChangeLog: () -> Boolean,
    private val scope: CoroutineScope,
    private val waitBeforeShow: suspend () -> Unit = { delay(2000) },
    private val onShow: () -> Unit,
) {
    private var pendingShow: Job? = null

    init {
        scope.launch {
            isLockedFlow.collect { locked ->
                if (locked) {
                    // The wait counts from the unlock, so the next unlock starts it anew.
                    pendingShow?.cancel()
                } else {
                    check()
                }
            }
        }
    }

    fun check() {
        // One offer at a time: the unlock and a resume may both ask within the wait.
        if (pendingShow?.isActive == true) return
        if (isLockedFlow.value || !shouldShowChangeLog()) return

        pendingShow = scope.launch {
            waitBeforeShow()
            // The notes may have been read from Settings during the wait.
            if (!isLockedFlow.value && shouldShowChangeLog()) {
                onShow()
            }
        }
    }
}
