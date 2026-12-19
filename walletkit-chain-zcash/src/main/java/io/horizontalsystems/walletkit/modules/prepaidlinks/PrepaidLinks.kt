package io.horizontalsystems.walletkit.modules.prepaidlinks

import cash.z.ecc.android.sdk.model.ZcashNetwork
import kotlinx.coroutines.CancellationException

// Prepaid links are mainnet only, like the wallet's Zcash adapter.
internal val PREPAID_LINK_NETWORK = ZcashNetwork.Mainnet

// The SDK, the wallet and the name resolver report failures with many exception types, all shown
// as an error; only cancellation passes through.
internal inline fun <T> attempt(block: () -> T): Result<T> =
    runCatching(block).onFailure { if (it is CancellationException) throw it }
