package io.horizontalsystems.walletkit.core.providers

import java.math.BigDecimal
import java.math.BigInteger
import java.net.URI
import java.time.Instant

/** Where whitelist requests are sent, and what one costs. */
data class RunebondConfig(
    val address: String,
    val minAmount: BigDecimal,
    val requestExpiryDays: Int,
) {
    companion object {
        /**
         * Where every whitelist request is sent. RUNEBond publishes the address as fixed, so it
         * is part of the app and never read from an answer: whoever could change an answer could
         * otherwise name where the user's RUNE goes.
         */
        const val ADDRESS = "thor1xazgmh7sv0p393t9ntj6q9p52ahycc8jjlaap9"

        /**
         * The most a request may cost. The amount does come from RUNEBond, which may raise its
         * anti-spam minimum; this bounds what a wrong answer can take from the wallet.
         */
        val MAX_REQUEST_AMOUNT: BigDecimal = BigDecimal.ONE

        // what RUNEBond publishes; used while its config is unreachable
        val Default = RunebondConfig(
            address = ADDRESS,
            minAmount = BigDecimal("0.1"),
            requestExpiryDays = 15,
        )
    }
}

/** A node its operator listed on RUNEBond as open to bond providers. */
data class RunebondNode(
    val nodeAddress: String,
    val operatorAddress: String?,
    // null when the operator gave the node no name
    val name: String?,
    val description: String?,
    val logoUrl: String?,
    val profileUrl: String?,
    val minBond: BigDecimal,
    val targetTotalBond: BigDecimal?,
    val feePercent: BigDecimal,
)

/** A request to a node operator to add the wallet's address as a bond provider. */
data class WhitelistRequest(
    val nodeAddress: String,
    val intendedBond: BigDecimal,
    val status: Status,
    // epoch milliseconds
    val requestedAt: Long?,
    val expiresAt: Long?,
    val txId: String?,
) {
    enum class Status {
        /** Waiting for the operator. */
        Pending,

        /** The operator added the address; the wallet can bond. */
        Approved,

        /** The wallet has RUNE bonded to the node. */
        Bonded,

        /** Expired, the node left the network, or the operator removed the address. */
        Rejected,

        /** A status this version does not know. */
        Unknown,
    }
}

/** A whitelist request found in the wallet's own transaction history. */
data class SentWhitelistRequest(
    val nodeAddress: String,
    val intendedBond: BigDecimal,
    val txId: String,
    // epoch milliseconds
    val sentAt: Long,
)

/** What the wallet's bonds have earned, after the operators' fees. */
data class RunebondRewards(
    val total: BigDecimal,
    val byNode: Map<String, BigDecimal>,
)

/** RUNEBond API answers turned into the models above; entries that do not parse are left out. */
object RunebondMapper {

    private const val RUNE_DECIMALS = 8
    private const val ADDRESS_PREFIX = "thor1"
    private const val MAX_BASIS_POINTS = 10_000
    private const val MAX_NAME_LENGTH = 40
    private const val HOST = "runebond.com"

    /**
     * Null when the answer cannot be trusted with a payment: it names another address than the
     * one RUNEBond is known by, or asks for more than a request may cost. The answer's address
     * is only compared; the one used is always [RunebondConfig.ADDRESS].
     */
    fun config(response: RunebondApi.ConfigResponse): RunebondConfig? {
        if (response.listingAddress != RunebondConfig.ADDRESS) return null
        val minAmount = amount(response.listingMinAmount)
            ?.takeIf { it.signum() > 0 && it <= RunebondConfig.MAX_REQUEST_AMOUNT }
            ?: return null

        return RunebondConfig(
            address = RunebondConfig.ADDRESS,
            minAmount = minAmount,
            requestExpiryDays = response.whitelistRequestExpiryDays?.takeIf { it > 0 }
                ?: RunebondConfig.Default.requestExpiryDays,
        )
    }

    fun nodes(response: RunebondApi.ListedNodesResponse): List<RunebondNode> =
        response.nodes.orEmpty().mapNotNull { it?.let(::node) }.distinctBy { it.nodeAddress }

    private fun node(node: RunebondApi.Node): RunebondNode? {
        val nodeAddress = address(node.nodeAddress) ?: return null
        val minBond = amount(node.minBond) ?: return null
        val feeBps = node.feeBps?.takeIf { it in 0..MAX_BASIS_POINTS } ?: return null

        return RunebondNode(
            nodeAddress = nodeAddress,
            operatorAddress = address(node.operatorAddress),
            name = name(node.name),
            description = node.description?.trim()?.takeIf { it.isNotEmpty() },
            logoUrl = runebondUrl(node.logoUrl),
            profileUrl = runebondUrl(node.profileUrl),
            minBond = minBond,
            targetTotalBond = amount(node.targetTotalBond)?.takeIf { it.signum() > 0 },
            feePercent = BigDecimal(feeBps).movePointLeft(2),
        )
    }

    /**
     * Requests of [address] only. Null when the answer is about another address, or has no list
     * of requests at all: neither is "no requests", which would let the user pay for one that is
     * already waiting. An empty list is.
     */
    fun requests(address: String, response: RunebondApi.WhitelistRequestsResponse): List<WhitelistRequest>? {
        if (response.address != address) return null
        val requests = response.requests ?: return null

        return requests.mapNotNull { it?.let { request -> request(address, request) } }
    }

    private fun request(address: String, request: RunebondApi.Request): WhitelistRequest? {
        if (request.providerAddress != address) return null
        val nodeAddress = address(request.nodeAddress) ?: return null

        return WhitelistRequest(
            nodeAddress = nodeAddress,
            intendedBond = amount(request.intendedBond) ?: BigDecimal.ZERO,
            status = when (request.status) {
                "pending" -> WhitelistRequest.Status.Pending
                "approved" -> WhitelistRequest.Status.Approved
                "bonded" -> WhitelistRequest.Status.Bonded
                "rejected" -> WhitelistRequest.Status.Rejected
                else -> WhitelistRequest.Status.Unknown
            },
            requestedAt = time(request.requestedAt),
            expiresAt = time(request.expiresAt),
            txId = request.txId?.takeIf { it.isNotBlank() },
        )
    }

    fun rewards(
        address: String,
        total: RunebondApi.RewardsResponse,
        byNode: RunebondApi.RewardsByNodeResponse,
    ): RunebondRewards? {
        if (total.address != address || byNode.address != address) return null
        val totalPaid = amount(total.totals?.totalPaid) ?: return null

        return RunebondRewards(
            total = totalPaid,
            byNode = byNode.nodes.orEmpty().mapNotNull { node ->
                val nodeAddress = address(node?.nodeAddress) ?: return@mapNotNull null
                val paid = amount(node?.totalPaid) ?: return@mapNotNull null
                nodeAddress to paid
            }.toMap(),
        )
    }

    // base units, as a non-negative whole number
    private fun amount(value: String?): BigDecimal? {
        val units = value?.toBigIntegerOrNull() ?: return null
        if (units < BigInteger.ZERO) return null

        return units.toBigDecimal().movePointLeft(RUNE_DECIMALS)
    }

    private fun address(value: String?): String? =
        value?.takeIf { it.startsWith(ADDRESS_PREFIX) && it.all { char -> char.isLetterOrDigit() } }

    // The operator writes the name. It titles a row the user taps to bond, so it is kept to
    // one short line that cannot push the rest of the row away or imitate another line.
    private fun name(value: String?): String? = value
        ?.replace(Regex("[\\s\\p{Cc}\\p{Cf}]+"), " ")
        ?.trim()
        ?.take(MAX_NAME_LENGTH)
        ?.trim()
        ?.takeIf { it.isNotEmpty() }

    // Logos are loaded, and the profile opened, without asking: only from RUNEBond's own hosts,
    // so a listing cannot point the app at an address of the operator's choosing.
    private fun runebondUrl(value: String?): String? {
        val uri = try {
            URI(value ?: return null)
        } catch (error: Exception) {
            return null
        }
        val host = uri.host?.lowercase() ?: return null
        if (uri.scheme != "https" || uri.userInfo != null) return null

        return value.takeIf { host == HOST || host.endsWith(".$HOST") }
    }

    private fun time(value: String?): Long? = try {
        value?.let { Instant.parse(it).toEpochMilli() }
    } catch (error: Exception) {
        null
    }
}

/** Memos RUNEBond reads from transactions sent to its address. */
object RunebondMemo {

    private const val WHITELIST_REQUEST = "TB:WHT"

    /** [amount] is the bond the provider intends to make, in base units. */
    fun whitelistRequest(nodeAddress: String, providerAddress: String, amount: BigInteger): String {
        require(amount.signum() > 0) { "The intended bond must be positive" }

        return "$WHITELIST_REQUEST:$nodeAddress:$providerAddress:$amount"
    }

    /** The node a whitelist request memo names, or null for any other memo. */
    fun whitelistRequestNode(memo: String?): String? = parse(memo)?.first

    /** The node and the intended bond, in base units, of a whitelist request memo. */
    fun parse(memo: String?): Pair<String, BigInteger>? {
        val parts = memo?.split(":") ?: return null
        if (parts.size < 5 || "${parts[0]}:${parts[1]}" != WHITELIST_REQUEST) return null
        val nodeAddress = parts[2].takeIf { it.isNotEmpty() } ?: return null
        val amount = parts[4].toBigIntegerOrNull()?.takeIf { it.signum() > 0 } ?: return null

        return nodeAddress to amount
    }
}
