package io.horizontalsystems.walletkit.modules.prepaidlinks

import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Hands a prepaid link from the link intake to the redeem screen. The link holds the link's
 * spending key, so it stays in memory here and never enters a page's serialized input.
 */
object PrepaidLinkRedeemRequests {

    private val _openRedeem = MutableStateFlow(false)
    val openRedeem: StateFlow<Boolean> = _openRedeem.asStateFlow()

    @Volatile
    private var pendingLink: String? = null
    private val handler = Handler(Looper.getMainLooper())
    private const val PENDING_LINK_MS = 10 * 60 * 1000L

    /**
     * Queues [httpsLink], the output of [PrepaidLinkDetector.normalize], for the redeem screen. With
     * [openFromMain] the main screen opens it; a page that opens the redeem screen itself passes
     * false, or the screen opens twice and the second finds no link.
     */
    fun submit(httpsLink: String, openFromMain: Boolean = true) {
        pendingLink = httpsLink
        if (openFromMain) _openRedeem.value = true
        // A link the redeem screen never takes, say behind the lock screen, is dropped from memory.
        handler.removeCallbacksAndMessages(null)
        handler.postDelayed({ take() }, PENDING_LINK_MS)
    }

    /** Clears the navigation signal once the redeem screen has been opened. */
    fun onOpened() {
        _openRedeem.value = false
    }

    /** Hands the link to the redeem screen exactly once. */
    @Synchronized
    fun take(): String? = pendingLink.also { pendingLink = null }
}
