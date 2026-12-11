package io.horizontalsystems.walletkit.core.managers

import io.horizontalsystems.walletkit.core.IAccountManager
import io.horizontalsystems.walletkit.core.isEvm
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
            val stored = dao.getAll(activeAccount.id, blockchainType).map { it.address }
            val kept = keptRecentAddresses(stored, address.hex, blockchainType.isEvm)
            dao.replace(
                RecentAddress(activeAccount.id, blockchainType, address.hex, currentTimeMillis()),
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
         * itself, and only as many as leave room for it within [LIMIT]. With [ignoreCase] another
         * spelling of [added] is the same address, as on EVM chains.
         */
        internal fun keptRecentAddresses(stored: List<String>, added: String, ignoreCase: Boolean): List<String> =
            stored.filterNot { it.equals(added, ignoreCase) }.take(LIMIT - 1)
    }
}
