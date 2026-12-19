package io.horizontalsystems.walletkit.modules.prepaidlinks

import io.horizontalsystems.walletkit.core.App
import java.math.BigDecimal

/** Amounts of prepaid links, in ZEC. */
internal object PrepaidLinkAmounts {

    const val ZEC_DECIMALS = 8
    private const val ZEC = "ZEC"

    fun format(amount: BigDecimal): String = App.numberFormatter.formatCoinFull(amount, ZEC, ZEC_DECIMALS)
}
