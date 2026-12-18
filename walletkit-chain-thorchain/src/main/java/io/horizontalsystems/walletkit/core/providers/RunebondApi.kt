package io.horizontalsystems.walletkit.core.providers

import retrofit2.http.GET
import retrofit2.http.Path
import retrofit2.http.Query

/**
 * RUNEBond integrators API (https://runebond.com/docs/integrators-api/).
 *
 * Read-only: whatever changes state is a THORChain transaction signed in the wallet. Every field is
 * nullable here and checked in [RunebondMapper], so a changed answer drops an entry instead of
 * crashing on it.
 */
interface RunebondApi {

    @GET("v1/runebond/config")
    suspend fun config(): ConfigResponse

    @GET("v1/runebond/listed-nodes")
    suspend fun listedNodes(): ListedNodesResponse

    @GET("v1/bond-providers/{address}/whitelist-requests")
    suspend fun whitelistRequests(
        @Path("address") address: String,
        @Query("limit") limit: Int,
    ): WhitelistRequestsResponse

    @GET("v1/bond-providers/{address}/rewards")
    suspend fun rewards(
        @Path("address") address: String,
        @Query("churns") churns: Int,
        @Query("limit") limit: Int,
    ): RewardsResponse

    @GET("v1/bond-providers/{address}/rewards/by-node")
    suspend fun rewardsByNode(
        @Path("address") address: String,
        @Query("churns") churns: Int,
    ): RewardsByNodeResponse

    data class ConfigResponse(
        val listingAddress: String?,
        val listingMinAmount: String?,
        val whitelistRequestExpiryDays: Int?,
    )

    data class ListedNodesResponse(val nodes: List<Node?>?)

    data class Node(
        val nodeAddress: String?,
        val operatorAddress: String?,
        val name: String?,
        val description: String?,
        val logoUrl: String?,
        val profileUrl: String?,
        val minBond: String?,
        val targetTotalBond: String?,
        val feeBps: Int?,
    )

    data class WhitelistRequestsResponse(
        val address: String?,
        val requests: List<Request?>?,
    )

    data class Request(
        val id: Long?,
        val nodeAddress: String?,
        val providerAddress: String?,
        val intendedBond: String?,
        val realBond: String?,
        val status: String?,
        val requestedAt: String?,
        val txId: String?,
        val expiresAt: String?,
    )

    data class RewardsResponse(
        val address: String?,
        val totals: Totals?,
    )

    data class Totals(val totalPaid: String?)

    data class RewardsByNodeResponse(
        val address: String?,
        val nodes: List<NodeRewards?>?,
    )

    data class NodeRewards(
        val nodeAddress: String?,
        val totalPaid: String?,
    )
}
