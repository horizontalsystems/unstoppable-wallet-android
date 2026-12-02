package io.horizontalsystems.walletkit.modules.main

import android.net.Uri
import io.horizontalsystems.walletkit.modules.coin.CoinPage
import io.horizontalsystems.walletkit.modules.market.platform.MarketPlatformPage
import io.horizontalsystems.walletkit.modules.market.topplatforms.Platform
import io.horizontalsystems.walletkit.modules.nav3.HSPage

/** Deeplinks produced by the market widget; they lead to read-only Market pages. */
object MarketDeepLinks {
    private const val COIN_PAGE = "coin-page"
    private const val TOP_PLATFORMS = "top-platforms"
    private val paths = listOf(COIN_PAGE, TOP_PLATFORMS)

    // The uid becomes a path segment of market API requests, and any app or web page can
    // open these links, so only the form real coin and platform uids have is let through.
    private val uidRegex = Regex("[A-Za-z0-9_-][A-Za-z0-9._-]*")

    fun isMarketDeepLink(deeplink: String, scheme: String): Boolean =
        path(deeplink, scheme) in paths

    /** Page a market deeplink opens, or null when it is not one, lacks its parameters or has a malformed uid. */
    fun page(uri: Uri, scheme: String): HSPage? {
        val path = path(uri.toString(), scheme)?.takeIf { it in paths } ?: return null
        // getQueryParameter throws on opaque URIs (e.g. `wc:...`, `bitcoin:...`, `unstoppable:coin-page?...`)
        if (!uri.isHierarchical) return null
        val uid = uri.getQueryParameter("uid")?.takeIf(::isValidUid) ?: return null
        return when (path) {
            COIN_PAGE -> CoinPage(CoinPage.Input(uid))
            TOP_PLATFORMS -> uri.getQueryParameter("title")?.let { MarketPlatformPage(Platform(uid, it)) }
            else -> null
        }
    }

    fun isValidUid(uid: String): Boolean = uidRegex.matches(uid)

    private fun path(deeplink: String, scheme: String): String? {
        if (!deeplink.startsWith("$scheme:")) return null
        return deeplink.removePrefix("$scheme:").trimStart('/').substringBefore('?')
    }
}
