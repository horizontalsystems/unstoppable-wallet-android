package io.horizontalsystems.walletkit.modules.thorchainbond

import java.math.BigDecimal
import java.math.BigInteger

/**
 * RUNE amounts as THORChain takes them: whole base units.
 *
 * An amount with more decimals than the token has cannot be sent as typed. Cutting the extra
 * digits off is not harmless: an unbond of less than one base unit would become an unbond of
 * zero, and zero asks THORChain for the whole bond. So such an amount is refused, never rounded.
 */
object ThorchainBondAmounts {

    fun isTooPrecise(amount: BigDecimal?, decimals: Int): Boolean =
        amount != null && amount.stripTrailingZeros().scale() > decimals

    /** @throws ArithmeticException when [amount] is not a whole number of base units */
    fun baseUnits(amount: BigDecimal, decimals: Int): BigInteger =
        amount.movePointRight(decimals).toBigIntegerExact()
}
