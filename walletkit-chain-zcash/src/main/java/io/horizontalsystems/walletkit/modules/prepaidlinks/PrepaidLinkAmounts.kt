package io.horizontalsystems.walletkit.modules.prepaidlinks

import io.horizontalsystems.walletkit.core.App
import java.math.BigDecimal

/** Amounts of prepaid links, in ZEC. */
internal object PrepaidLinkAmounts {

    const val ZEC_DECIMALS = 8
    private const val ZEC = "ZEC"

    // The redeem's ZIP-317 fee: one Orchard input swept to one output, two actions of 5,000 zats.
    val REDEEM_FEE_RESERVE: BigDecimal = BigDecimal("0.0001")

    // The SDK reports a link holding 10,000 zats or less as empty, so a link must hold more.
    val MIN_AMOUNT: BigDecimal = BigDecimal("0.0001")

    fun format(amount: BigDecimal): String = App.numberFormatter.formatCoinFull(amount, ZEC, ZEC_DECIMALS)

    /** What the link wallet receives so the recipient is left with exactly [amount]. */
    fun fundingAmount(amount: BigDecimal): BigDecimal = amount + REDEEM_FEE_RESERVE

    /** The ZEC amount typed as [text], or null when it is not an amount a link can hold. */
    fun parse(text: String): BigDecimal? {
        val amount = text.trim().replace(',', '.').toBigDecimalOrNull() ?: return null
        return amount.takeIf { it >= MIN_AMOUNT && it.stripTrailingZeros().scale() <= ZEC_DECIMALS }
    }
}
