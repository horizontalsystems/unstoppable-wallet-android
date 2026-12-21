package io.horizontalsystems.walletkit.modules.thorchainbond

import io.horizontalsystems.walletkit.core.adapters.ThorchainBond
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

    /**
     * What is bonded on [bonds] in all, or null when that is not known: the nodes that list the
     * wallet have never been read (checklist NET-1). An empty list is then the lack of an
     * answer and not "nothing bonded". A list with a node in it is no total either: it holds
     * only the node the wallet just bonded to, and there may be others.
     */
    fun total(bonds: List<ThorchainBond>, known: Boolean): BigDecimal? =
        if (known) bonds.fold(BigDecimal.ZERO) { total, bond -> total + bond.amount } else null

    /** @throws ArithmeticException when [amount] is not a whole number of base units */
    fun baseUnits(amount: BigDecimal, decimals: Int): BigInteger =
        amount.movePointRight(decimals).toBigIntegerExact()
}
