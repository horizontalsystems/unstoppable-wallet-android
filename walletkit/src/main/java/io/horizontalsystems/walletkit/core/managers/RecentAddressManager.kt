package io.horizontalsystems.walletkit.core.managers

import io.horizontalsystems.walletkit.core.IAccountManager
import io.horizontalsystems.walletkit.core.storage.RecentAddressDao
import io.horizontalsystems.walletkit.entities.Address
import io.horizontalsystems.walletkit.entities.RecentAddress
import io.horizontalsystems.marketkit.models.BlockchainType

/** The addresses the active wallet last sent to, kept per blockchain. */
class RecentAddressManager(
    private val accountManager: IAccountManager,
    private val dao: RecentAddressDao,
    private val actionCompletedDelegate: ActionCompletedDelegate,
    private val currentTimeMillis: () -> Long = System::currentTimeMillis,
) {

    fun setRecentAddress(address: Address, blockchainType: BlockchainType) {
        accountManager.activeAccount?.let { activeAccount ->
            val rows = dao.getAll(activeAccount.id, blockchainType)
            val stored = rows.map { it.address }
            val kept = keptRecentAddresses(stored, address.hex)
            val timestamp = nextTimestamp(currentTimeMillis(), rows.maxOfOrNull { it.timestamp })
            dao.replace(
                RecentAddress(activeAccount.id, blockchainType, address.hex, timestamp),
                stored - kept.toSet()
            )
            actionCompletedDelegate.notifyContactAdded()
        }
    }

    /** Newest first, at most [LIMIT]. */
    fun getRecentAddresses(blockchainType: BlockchainType): List<String> {
        return accountManager.activeAccount?.let { activeAccount ->
            dao.getAll(activeAccount.id, blockchainType).map { it.address }.take(LIMIT)
        } ?: listOf()
    }

    companion object {
        const val LIMIT = 3

        /**
         * What stays of [stored] (newest first) once [added] goes in front of it: not [added]
         * itself in any letter case, and only as many as leave room for it within [LIMIT].
         */
        internal fun keptRecentAddresses(stored: List<String>, added: String): List<String> =
            stored.filterNot { it.equals(added, ignoreCase = true) }.take(LIMIT - 1)

        /**
         * The timestamp of an address saved at [now]. It orders the rows, so it has to be later
         * than [newestStored] even when the device clock has been set back since.
         */
        internal fun nextTimestamp(now: Long, newestStored: Long?): Long =
            if (newestStored == null) now else maxOf(now, newestStored + 1)
    }
}
