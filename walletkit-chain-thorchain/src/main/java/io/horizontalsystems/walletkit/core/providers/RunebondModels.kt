package io.horizontalsystems.walletkit.core.providers

import io.horizontalsystems.thorchainkit.models.Address
import io.horizontalsystems.thorchainkit.models.AddressValidationException
import io.horizontalsystems.thorchainkit.network.Network
import java.math.BigDecimal
import java.math.BigInteger
import java.net.URI
import java.net.URISyntaxException
import java.time.Instant
import java.time.format.DateTimeParseException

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
    private const val MAX_BASIS_POINTS = 10_000
    private const val MAX_NAME_LENGTH = 40
    private const val MAX_DESCRIPTION_LENGTH = 600
    private const val HOST = "runebond.com"

    /**
     * Null when the answer cannot be trusted with a payment: it names another address than the
     * one RUNEBond is known by, or asks for more than a request may cost. The answer's address
     * is only compared; the one used is always [RunebondConfig.ADDRESS].
     */
    fun config(response: RunebondApi.ConfigResponse): RunebondConfig? {
        val minAmount = amount(response.listingMinAmount)
            ?.takeIf { it.signum() > 0 && it <= RunebondConfig.MAX_REQUEST_AMOUNT }

        return minAmount?.takeIf { response.listingAddress == RunebondConfig.ADDRESS }?.let {
            RunebondConfig(
                address = RunebondConfig.ADDRESS,
                minAmount = it,
                requestExpiryDays = response.whitelistRequestExpiryDays?.takeIf { days -> days > 0 }
                    ?: RunebondConfig.Default.requestExpiryDays,
            )
        }
    }

    fun nodes(response: RunebondApi.ListedNodesResponse): List<RunebondNode> =
        response.nodes.orEmpty().mapNotNull { it?.let(::node) }.distinctBy { it.nodeAddress }

    private fun node(node: RunebondApi.Node): RunebondNode? {
        val nodeAddress = address(node.nodeAddress)
        val minBond = amount(node.minBond)
        val feeBps = node.feeBps?.takeIf { it in 0..MAX_BASIS_POINTS }

        return if (nodeAddress == null || minBond == null || feeBps == null) {
            null
        } else {
            RunebondNode(
                nodeAddress = nodeAddress,
                operatorAddress = address(node.operatorAddress),
                name = text(node.name, MAX_NAME_LENGTH, singleLine = true),
                description = text(node.description, MAX_DESCRIPTION_LENGTH, singleLine = false),
                logoUrl = runebondUrl(node.logoUrl),
                profileUrl = runebondUrl(node.profileUrl),
                minBond = minBond,
                targetTotalBond = amount(node.targetTotalBond)?.takeIf { it.signum() > 0 },
                feePercent = BigDecimal(feeBps).movePointLeft(2),
            )
        }
    }

    /**
     * Requests of [address] only. Null when the answer is about another address, or has no list
     * of requests at all: neither is "no requests", which would let the user pay for one that is
     * already waiting. An empty list is.
     */
    fun requests(address: String, response: RunebondApi.WhitelistRequestsResponse): List<WhitelistRequest>? =
        response.requests
            ?.takeIf { response.address == address }
            ?.mapNotNull { it?.let { request -> request(address, request) } }

    private fun request(address: String, request: RunebondApi.Request): WhitelistRequest? =
        address(request.nodeAddress)?.takeIf { request.providerAddress == address }?.let { nodeAddress ->
            WhitelistRequest(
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
    ): RunebondRewards? =
        amount(total.totals?.totalPaid)?.takeIf { total.address == address && byNode.address == address }?.let { paid ->
            RunebondRewards(
                total = paid,
                byNode = byNode.nodes.orEmpty().mapNotNull { node ->
                    address(node?.nodeAddress)?.let { nodeAddress ->
                        amount(node?.totalPaid)?.let { nodeAddress to it }
                    }
                }.toMap(),
            )
        }

    // base units, as a non-negative whole number
    private fun amount(value: String?): BigDecimal? = value
        ?.toBigIntegerOrNull()
        ?.takeIf { it.signum() >= 0 }
        ?.toBigDecimal()
        ?.movePointLeft(RUNE_DECIMALS)

    // A THORChain address in full: encoding, checksum, prefix and length (checklist ADDR-1),
    // returned in the one form the kit writes it in, so it compares equal to the wallet's own
    // and to what the chain reports (ADDR-2). Anything else is not an address.
    fun address(value: String?): String? = try {
        value?.let { Address.fromString(it, Network.Mainnet).toString() }
    } catch (_: AddressValidationException) {
        null
    }

    // The operator writes the name and the description. The name titles a row the user taps to
    // bond, so it is one short line that cannot push the rest of the row away or imitate
    // another line. The description keeps its paragraphs, but no control or invisible
    // formatting characters (they can reorder what is read), and no length that buries the
    // app's own notes under it.
    private fun text(value: String?, maxLength: Int, singleLine: Boolean): String? {
        val cleaned = if (singleLine) {
            value?.replace(Regex("[\\s\\p{Cc}\\p{Cf}]+"), " ")
        } else {
            value?.replace(Regex("[\\p{Cc}\\p{Cf}&&[^\\n]]"), "")?.replace(Regex("\\n{3,}"), "\n\n")
        }

        return cleaned?.trim()?.take(maxLength)?.trim()?.takeIf { it.isNotEmpty() }
    }

    // Logos are loaded, and the profile opened, without asking: only from RUNEBond's own hosts,
    // so a listing cannot point the app at an address of the operator's choosing.
    private fun runebondUrl(value: String?): String? {
        val uri = try {
            value?.let(::URI)
        } catch (_: URISyntaxException) {
            null
        }
        val host = uri?.host?.lowercase()
        val trusted = uri?.scheme == "https" && uri.userInfo == null &&
            host != null && (host == HOST || host.endsWith(".$HOST"))

        return value.takeIf { trusted }
    }

    // Null for a time that cannot be read: not a timestamp at all, or one so far off that it
    // does not fit in milliseconds (Instant takes years up to 999999999). Either leaves that
    // one time unknown; neither may fail the list it is in.
    private fun time(value: String?): Long? = try {
        value?.let { Instant.parse(it).toEpochMilli() }
    } catch (_: DateTimeParseException) {
        null
    } catch (_: ArithmeticException) {
        null
    }
}

/** Memos RUNEBond reads from transactions sent to its address. */
object RunebondMemo {

    private const val WHITELIST_REQUEST = "TB:WHT"

    // TB : WHT : <node> : <provider> : <amount> [: <affiliate>]
    private const val NODE = 2
    private const val PROVIDER = 3
    private const val AMOUNT = 4

    /** [amount] is the bond the provider intends to make, in base units. */
    fun whitelistRequest(nodeAddress: String, providerAddress: String, amount: BigInteger): String {
        require(amount.signum() > 0) { "The intended bond must be positive" }

        return "$WHITELIST_REQUEST:$nodeAddress:$providerAddress:$amount"
    }

    /** The node a whitelist request of [walletAddress] names, or null for any other memo. */
    fun whitelistRequestNode(memo: String?, walletAddress: String): String? = parse(memo, walletAddress)?.first

    /**
     * The node and the intended bond, in base units, of a whitelist request made for
     * [walletAddress]. The node must be a THORChain address in full. A memo that names another
     * address as the provider asks for that address, not for this wallet, and is not parsed.
     */
    fun parse(memo: String?, walletAddress: String): Pair<String, BigInteger>? {
        val parts = memo?.split(":")?.takeIf { it.size > AMOUNT && "${it[0]}:${it[1]}" == WHITELIST_REQUEST }
        val nodeAddress = RunebondMapper.address(parts?.get(NODE))
        val provider = parts?.get(PROVIDER).orEmpty()
        val ownRequest = provider.isEmpty() || provider.equals(walletAddress, ignoreCase = true)
        val amount = parts?.get(AMOUNT)?.toBigIntegerOrNull()?.takeIf { it.signum() > 0 }

        return if (nodeAddress == null || amount == null || !ownRequest) null else nodeAddress to amount
    }
}
