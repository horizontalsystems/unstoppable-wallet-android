package io.horizontalsystems.walletkit.modules.thorchainbond

import io.horizontalsystems.walletkit.core.adapters.ThorchainBond

/**
 * Which nodes the Bonding page leaves out because the user hid them.
 *
 * A node stays on the page for as long as it lists the wallet as a bond provider, and only the
 * node's operator can end that. A node that is abandoned, or that the user never means to bond
 * to, would otherwise be there for good. Only a node holding none of the wallet's RUNE can be
 * hidden: bonded RUNE is part of the balance and is never out of sight.
 */
object ThorchainHiddenNodes {

    fun canHide(bond: ThorchainBond): Boolean = bond.amount.signum() == 0

    fun isHidden(bond: ThorchainBond, hidden: Set<String>): Boolean =
        canHide(bond) && bond.nodeAddress in hidden

    /**
     * [hidden] without the nodes that now hold a bond. Bonding to a node brings it back, and it
     * stays back after the bond is returned: the user has shown they use it.
     *
     * A hidden node missing from [bonds] is kept. The list can come up short while it loads, and
     * forgetting the choice then would bring every hidden node back.
     */
    fun withoutBonded(hidden: Set<String>, bonds: List<ThorchainBond>): Set<String> {
        val bonded = bonds.filterNot(::canHide).map { it.nodeAddress }.toSet()

        return hidden - bonded
    }
}
