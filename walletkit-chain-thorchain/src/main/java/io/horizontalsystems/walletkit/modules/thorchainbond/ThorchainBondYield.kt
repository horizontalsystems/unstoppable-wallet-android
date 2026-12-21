package io.horizontalsystems.walletkit.modules.thorchainbond

import java.math.BigDecimal
import java.math.RoundingMode

/**
 * What a bond earns a year at the pace of the current churn period.
 *
 * A node's rewards are paid at each churn, a few days apart, and the node shows what it has earned
 * since the last one. Stretching that to a year gives a rate, already net of the operator's fee
 * when the reward is. It is a reading of one period, not a promise: it moves from churn to churn,
 * and is zero for a node that is not active.
 */
object ThorchainBondYield {

    private const val SECONDS_IN_YEAR = 365L * 24 * 60 * 60

    // Minutes after a churn there is next to nothing earned and next to no time passed, and
    // their ratio says nothing.
    private const val MIN_PERIOD = 60L * 60

    /**
     * The seconds a reward took to build up: from the last churn to the moment the reward was
     * read. Null while either is unknown.
     *
     * Not to the present. A reward that could not be read again stays as it was, and measured
     * against a period that keeps growing it would give a rate that falls on its own.
     */
    fun period(lastChurn: Long?, rewardsReadAt: Long?): Long? {
        if (lastChurn == null || rewardsReadAt == null) return null

        return rewardsReadAt - lastChurn
    }

    /** In percent, one decimal; null when there is no bond or the period is too short to tell. */
    fun apr(reward: BigDecimal, bond: BigDecimal, secondsSinceChurn: Long): BigDecimal? {
        if (bond.signum() <= 0 || reward.signum() < 0 || secondsSinceChurn < MIN_PERIOD) return null

        return reward
            .multiply(BigDecimal(SECONDS_IN_YEAR))
            .multiply(BigDecimal(100))
            .divide(bond.multiply(BigDecimal(secondsSinceChurn)), 1, RoundingMode.HALF_UP)
    }
}
