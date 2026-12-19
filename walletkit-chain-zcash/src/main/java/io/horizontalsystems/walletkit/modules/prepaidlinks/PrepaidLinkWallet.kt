package io.horizontalsystems.walletkit.modules.prepaidlinks

import kotlinx.coroutines.sync.Mutex

/** The temporary wallet the SDK opens for a prepaid link. */
internal object PrepaidLinkWallet {

    // The SDK opens one temporary wallet per link at a time. The redeem screen holds this for as
    // long as it is open; background checks skip a turn instead of waiting.
    val lock = Mutex()
}
