package io.horizontalsystems.walletkit

import com.google.gson.Gson
import io.horizontalsystems.thorchainkit.models.CoinTransfer
import io.horizontalsystems.thorchainkit.models.Transaction
import io.horizontalsystems.walletkit.core.providers.RunebondApi
import io.horizontalsystems.walletkit.core.providers.RunebondConfig
import io.horizontalsystems.walletkit.core.providers.RunebondError
import io.horizontalsystems.walletkit.core.providers.RunebondMapper
import io.horizontalsystems.walletkit.core.providers.RunebondMemo
import io.horizontalsystems.walletkit.core.providers.RunebondProvider
import io.horizontalsystems.walletkit.core.providers.RunebondRequests
import io.horizontalsystems.walletkit.core.providers.SentWhitelistRequest
import io.horizontalsystems.walletkit.core.providers.WhitelistRequest
import io.horizontalsystems.walletkit.core.providers.WhitelistRequest.Status
import io.horizontalsystems.walletkit.modules.thorchainbond.ThorchainBondRequests
import io.horizontalsystems.walletkit.modules.thorchainbond.ThorchainWhitelistRequestRules
import io.horizontalsystems.walletkit.modules.thorchainbond.WhitelistRequestError
import kotlinx.coroutines.runBlocking
import okhttp3.Headers
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response
import java.io.IOException
import java.math.BigDecimal
import java.math.BigInteger
import java.util.concurrent.TimeUnit

// The JSON below is cut from answers of the live RUNEBond API on 2026-12-18.
private const val NODE = "thor13670n6knuqzmhvkz09g7tcskj4afmwmepqrcxw"

class RunebondTest {

    private val gson = Gson()
    private val user = "thor1sd8lwwedynx0ysnkmt7ajudelj6rkr5h45469d"
    private val node = "thor13670n6knuqzmhvkz09g7tcskj4afmwmepqrcxw"
    private val otherNode = "thor1a7vpyxt4wkyl9fdd7mumnt8s6v4akq8ucx450x"

    private inline fun <reified T> parse(json: String): T = gson.fromJson(json, T::class.java)

    private fun assertAmount(expected: String, actual: BigDecimal?) {
        assertTrue("expected $expected, was $actual", actual != null && BigDecimal(expected).compareTo(actual) == 0)
    }

    // Mapping

    @Test
    fun config_isRead() {
        val config = RunebondMapper.config(
            parse(
                """{"listingAddress":"thor1xazgmh7sv0p393t9ntj6q9p52ahycc8jjlaap9","listingMinAmount":"10000000",
                "whitelistRequestExpiryDays":15,"vaultLow":"2000000000","memos":{"whitelistRequest":"TB:WHT:<node>:<provider>:<amount>"}}"""
            )
        )!!

        assertEquals("thor1xazgmh7sv0p393t9ntj6q9p52ahycc8jjlaap9", config.address)
        assertAmount("0.1", config.minAmount)
        assertEquals(15, config.requestExpiryDays)
        // what is hardcoded for when the config cannot be read is what the config says
        assertEquals(RunebondConfig.Default.address, config.address)
        assertAmount("0.1", RunebondConfig.Default.minAmount)
    }

    private fun configJson(address: String?, amount: String) =
        """{"listingAddress":${address?.let { "\"$it\"" }},"listingMinAmount":"$amount","whitelistRequestExpiryDays":15}"""

    @Test
    fun config_withoutAnAddressOrAmount_isNotUsed() {
        assertNull(RunebondMapper.config(parse(configJson(null, "10000000"))))
        assertNull(RunebondMapper.config(parse(configJson(RunebondConfig.ADDRESS, "0"))))
        assertNull(RunebondMapper.config(parse(configJson("https://evil.example", "10000000"))))
    }

    // The request's RUNE goes to the address in the config. Whoever can change the answer must
    // not be able to choose it: only RUNEBond's known address is accepted.
    @Test
    fun config_namingAnotherAddress_isNotTrusted() {
        // a valid THORChain address, just not RUNEBond's
        assertNull(RunebondMapper.config(parse(configJson(user, "10000000"))))
        assertNull(RunebondMapper.config(parse(configJson(RunebondConfig.ADDRESS.uppercase(), "10000000"))))
        assertNull(RunebondMapper.config(parse(configJson(RunebondConfig.ADDRESS + "x", "10000000"))))
    }

    // RUNEBond may raise its anti-spam minimum; an answer cannot make a request cost any amount
    @Test
    fun config_amountIsBounded() {
        assertAmount("0.5", RunebondMapper.config(parse(configJson(RunebondConfig.ADDRESS, "50000000")))!!.minAmount)
        assertAmount("1", RunebondMapper.config(parse(configJson(RunebondConfig.ADDRESS, "100000000")))!!.minAmount)
        assertNull(RunebondMapper.config(parse(configJson(RunebondConfig.ADDRESS, "100000001"))))
        assertNull(RunebondMapper.config(parse(configJson(RunebondConfig.ADDRESS, "5000000000"))))
    }

    @Test
    fun nodes_areRead_inTheOrderGiven() {
        val nodes = RunebondMapper.nodes(
            parse(
                """{"nodes":[
                {"nodeAddress":"thor1txggeaqt0jd76wyxg70re4ln6ww3hdujzhdjdl","operatorAddress":"thor1jdcay9hr6q52slsdp29p6w72mwvzhzr9q23dht",
                 "name":"Valhalla","description":null,"logoUrl":"https://api.runebond.com/api/images/Qm/logo",
                 "profileUrl":"https://thor1txggeaqt0jd76wyxg70re4ln6ww3hdujzhdjdl.runebond.com","minBond":"1000000000000",
                 "targetTotalBond":"100000000000000","feeBps":500,"listedAt":"2026-12-17T17:17:34.482Z"},
                {"nodeAddress":"$node","operatorAddress":"thor1ph7s0x0ucvlhjdwpc75lgggh7rfsn8qgz5fcat",
                 "name":"RUNEBond","description":"Official RUNEBond node.","logoUrl":"http://insecure.example/logo",
                 "profileUrl":null,"minBond":"100000000000","targetTotalBond":null,"feeBps":1484,"listedAt":"2026-12-11T15:03:17.621Z"}
                ]}"""
            )
        )

        assertEquals(listOf("Valhalla", "RUNEBond"), nodes.map { it.name })

        val valhalla = nodes[0]
        assertAmount("10000", valhalla.minBond)
        assertAmount("1000000", valhalla.targetTotalBond)
        assertAmount("5", valhalla.feePercent)
        assertNull(valhalla.description)
        assertEquals("https://api.runebond.com/api/images/Qm/logo", valhalla.logoUrl)

        // an older listing has no target; a link that is not https is not followed
        val runebond = nodes[1]
        assertNull(runebond.targetTotalBond)
        assertNull(runebond.logoUrl)
        assertNull(runebond.profileUrl)
        assertAmount("14.84", runebond.feePercent)
    }

    // checklist ADDR-1 and ADDR-2: an address is checked in full, and kept in one form
    @Test
    fun nodeAddress_isValidatedInFull_andKeptInItsCanonicalForm() {
        fun address(value: String) = RunebondMapper.nodes(parse(nodeJson("N", null, null).replace(node, value)))
            .singleOrNull()?.nodeAddress

        assertEquals(node, address(node))
        // bech32 allows an all-upper-case form of the same address
        assertEquals(node, address(node.uppercase()))
        // right prefix and characters, wrong checksum
        assertNull(address(node.dropLast(1) + if (node.last() == 'q') "p" else "q"))
        assertNull(address("thor1node"))
        assertNull(address("thor1"))
        // a valid address of another chain
        assertNull(address("maya1" + node.removePrefix("thor1")))
    }

    @Test
    fun nodes_thatDoNotParse_areLeftOut() {
        val nodes = RunebondMapper.nodes(
            parse(
                """{"nodes":[
                null,
                {"nodeAddress":"not an address","name":"A","minBond":"1","feeBps":100},
                {"nodeAddress":"$node","name":"B","minBond":"-5","feeBps":100},
                {"nodeAddress":"$node","name":"C","minBond":"1.5","feeBps":100},
                {"nodeAddress":"$node","name":"D","minBond":"100","feeBps":20000},
                {"nodeAddress":"$node","name":"  ","minBond":"100","feeBps":0},
                {"nodeAddress":"$node","name":"Duplicate","minBond":"100","feeBps":0}
                ]}"""
            )
        )

        // only the sixth is whole; a blank name is no name
        assertEquals(1, nodes.size)
        assertEquals(node, nodes.single().nodeAddress)
        assertNull(nodes.single().name)
        assertTrue(RunebondMapper.nodes(parse("{}")).isEmpty())
    }

    private fun nodeJson(name: String?, logoUrl: String?, profileUrl: String?): String {
        fun quoted(value: String?) = value?.let { gson.toJson(it) } ?: "null"

        return """{"nodes":[{"nodeAddress":"$node","name":${quoted(name)},"logoUrl":${quoted(logoUrl)},
            "profileUrl":${quoted(profileUrl)},"minBond":"100","feeBps":100}]}"""
    }

    // the operator writes the description too; it is shown above the app's own notes
    @Test
    fun nodeDescription_keepsItsParagraphs_butNoHiddenCharactersOrEndlessLength() {
        fun description(value: String) = RunebondMapper.nodes(
            parse(nodeJson("N", null, null).replace("\"feeBps\"", "\"description\":${gson.toJson(value)},\"feeBps\""))
        ).single().description

        assertEquals("First.\n\nSecond.", description("  First.\n\n\n\n\nSecond.\n"))
        // a right-to-left override reorders what is read; a zero-width space hides a difference
        assertEquals("Send to thor1abc", description("Send to \u202Ethor1\u200Babc"))
        assertEquals(600, description("x".repeat(5000))!!.length)
        assertNull(description("\u200B\n"))
    }

    // the operator writes the name, and it titles a row the user taps to bond
    @Test
    fun nodeName_isKeptToOneShortLine() {
        fun name(value: String) = RunebondMapper.nodes(parse(nodeJson(value, null, null))).single().name

        assertEquals("Valhalla", name("  Valhalla\n"))
        assertEquals("Real Node Active", name("Real Node\n\n\tActive"))
        // a zero-width character, used to make two names look alike, does not survive
        assertEquals("a b", name("a\u200Bb"))
        assertEquals(40, name("x".repeat(500))!!.length)
        assertNull(name("\n \t"))
    }

    // logos are loaded and the profile opened without asking: from RUNEBond's hosts only
    @Test
    fun nodeLinks_areTakenFromRunebondHostsOnly() {
        fun links(logo: String?, profile: String?) =
            RunebondMapper.nodes(parse(nodeJson("N", logo, profile))).single().let { it.logoUrl to it.profileUrl }

        assertEquals(
            "https://api.runebond.com/api/images/Qm/logo" to "https://$node.runebond.com",
            links("https://api.runebond.com/api/images/Qm/logo", "https://$node.runebond.com")
        )
        assertEquals("https://runebond.com/a.png" to null, links("https://runebond.com/a.png", null))

        assertEquals(null to null, links("https://tracker.example/pixel.png", "https://phish.example/login"))
        assertEquals(null to null, links("http://api.runebond.com/logo", "http://runebond.com"))
        // look-alikes of the host
        assertEquals(null to null, links("https://runebond.com.evil.example/a", "https://evilrunebond.com/a"))
        assertEquals(null to null, links("https://runebond.com@evil.example/a", "https://evil.example/runebond.com"))
        assertEquals(null to null, links("not a url", "javascript:alert(1)"))
    }

    private fun requestJson(status: String, nodeAddress: String = node, provider: String = user, expiresAt: String? = null) =
        """{"id":538,"nodeAddress":"$nodeAddress","providerAddress":"$provider","intendedBond":"280000000000",
        "realBond":"673299960134","status":"$status","requestedAt":"2026-12-15T21:50:29.386Z","height":29112187,
        "txId":"68AA7EBFB99924F8EA2F9FCDF8637D347E855457E53AFC55F8503717AC301C19",
        "expiresAt":${expiresAt?.let { "\"$it\"" }}}"""

    @Test
    fun requests_areRead_withEachStatus() {
        val requests = RunebondMapper.requests(
            user,
            parse<RunebondApi.WhitelistRequestsResponse>(
                """{"address":"$user","counts":{"pending":1},"requests":[
                ${requestJson("pending", expiresAt = "2026-12-30T21:50:29.386Z")},
                ${requestJson("approved")},${requestJson("bonded")},${requestJson("rejected")},${requestJson("on hold")}
                ],"pagination":{"limit":50,"offset":0,"total":5}}"""
            )
        )!!

        assertEquals(
            listOf(Status.Pending, Status.Approved, Status.Bonded, Status.Rejected, Status.Unknown),
            requests.map { it.status }
        )
        val pending = requests.first()
        assertEquals(node, pending.nodeAddress)
        assertAmount("2800", pending.intendedBond)
        assertEquals(1797371429386L, pending.requestedAt)
        assertEquals(1798667429386L, pending.expiresAt)
        assertEquals("68AA7EBFB99924F8EA2F9FCDF8637D347E855457E53AFC55F8503717AC301C19", pending.txId)
        assertNull(requests[1].expiresAt)
    }

    // One time RUNEBond gives that cannot be held leaves that time unknown. It must not take
    // the wallet's other requests down with it.
    @Test
    fun requests_withATimeTooFarOffToHold_keepTheRequest_andTheRestOfTheList() {
        val response = gson.fromJson(
            """{"address":"$user","requests":[
                ${requestJson("pending", expiresAt = "+999999999-12-31T23:59:59Z")},
                ${requestJson("approved", nodeAddress = otherNode)}
            ]}""",
            RunebondApi.WhitelistRequestsResponse::class.java
        )

        val requests = RunebondMapper.requests(user, response)!!

        assertEquals(2, requests.size)
        assertNull(requests.first { it.status == Status.Pending }.expiresAt)
    }

    @Test
    fun requests_ofAnotherAddress_areNotTaken() {
        val other = "thor1mr4ewx6dnsd07n39cg2grujxl54l4zty2g7ywa"

        // The whole answer is about someone else. That is an answer gone wrong, not "no
        // requests": an empty list would let the user pay for a request that is already waiting.
        assertNull(RunebondMapper.requests(user, parse("""{"address":"$other","requests":[${requestJson("pending")}]}""")))
        assertNull(RunebondMapper.requests(user, parse("""{"requests":[]}""")))
        // one entry is
        val mixed = RunebondMapper.requests(
            user,
            parse("""{"address":"$user","requests":[${requestJson("pending", provider = other)},${requestJson("approved")}]}""")
        )!!
        assertEquals(listOf(Status.Approved), mixed.map { it.status })
        // an address with no requests is an empty list
        assertTrue(RunebondMapper.requests(user, parse("""{"address":"$user","requests":[]}"""))!!.isEmpty())
        // an answer that does not say is not one
        assertNull(RunebondMapper.requests(user, parse("""{"address":"$user"}""")))
        assertNull(RunebondMapper.requests(user, parse("""{"address":"$user","requests":null}""")))
    }

    @Test
    fun rewards_areRead() {
        val rewards = RunebondMapper.rewards(
            address = user,
            total = parse(
                """{"address":"$user","totals":{"totalPaid":"128759815511","churnCount":115,
                "lastChurn":{"blockNumber":29125592,"timestamp":"2026-12-16T21:21:12.684Z","amount":"9380400162"}},"series":[],"payouts":[]}"""
            ),
            byNode = parse(
                """{"address":"$user","nodes":[
                {"nodeAddress":"$node","churnsPaid":1,"totalPaid":"0"},
                {"nodeAddress":"$otherNode","churnsPaid":115,"totalPaid":"128759815511"},
                {"nodeAddress":"$otherNode-","totalPaid":"5"}, null
                ]}"""
            ),
        )!!

        assertAmount("1287.59815511", rewards.total)
        assertEquals(setOf(node, otherNode), rewards.byNode.keys)
        assertAmount("0", rewards.byNode[node])
        assertAmount("1287.59815511", rewards.byNode[otherNode])
    }

    @Test
    fun rewards_withoutATotal_orOfAnotherAddress_areNotUsed() {
        val byNode = parse<RunebondApi.RewardsByNodeResponse>("""{"address":"$user","nodes":[]}""")

        assertNull(RunebondMapper.rewards(user, parse("""{"address":"$user","totals":{}}"""), byNode))
        assertNull(RunebondMapper.rewards(user, parse("""{"address":"$otherNode","totals":{"totalPaid":"1"}}"""), byNode))
    }

    // Memo

    @Test
    fun whitelistRequestMemo_hasTheFormRunebondReads() {
        assertEquals(
            "TB:WHT:$node:$user:50000000000",
            RunebondMemo.whitelistRequest(node, user, BigInteger("50000000000"))
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun whitelistRequestMemo_needsAnAmount() {
        RunebondMemo.whitelistRequest(node, user, BigInteger.ZERO)
    }

    @Test
    fun whitelistRequestNode_isReadFromItsMemoOnly() {
        assertEquals(node, RunebondMemo.whitelistRequestNode("TB:WHT:$node:$user:50000000000", user))
        assertEquals(node, RunebondMemo.whitelistRequestNode("TB:WHT:$node::50000000000:affiliate", user))
        assertNull(RunebondMemo.whitelistRequestNode("BOND:$node", user))
        assertNull(RunebondMemo.whitelistRequestNode("TB:DELIST:$node", user))
        assertNull(RunebondMemo.whitelistRequestNode("TB:WHT:$node", user))
        assertNull(RunebondMemo.whitelistRequestNode("TB:WHT::$user:5", user))
        assertNull(RunebondMemo.whitelistRequestNode(null, user))
        // a request made for another address is not this wallet's (checklist HIST-6)
        assertNull(RunebondMemo.whitelistRequestNode("TB:WHT:$node:$node:50000000000", user))
        assertEquals(node, RunebondMemo.whitelistRequestNode("TB:WHT:$node:${user.uppercase()}:50000000000", user))
        // the node must be an address in full, not only look like one
        assertNull(RunebondMemo.whitelistRequestNode("TB:WHT:thor1node:$user:50000000000", user))
    }

    // Rules

    private fun error(
        amount: String?,
        spendable: String = "1200",
        whitelisted: Boolean = false,
        pending: Boolean = false,
    ) = ThorchainWhitelistRequestRules.error(
        amount = amount?.let(::BigDecimal),
        minBond = BigDecimal("1000"),
        spendable = BigDecimal(spendable),
        cost = BigDecimal("0.12"),
        whitelisted = whitelisted,
        pending = pending,
        decimals = 8,
    )

    @Test
    fun request_isAllowed_fromTheMinimumUp() {
        assertNull(error("1000"))
        assertNull(error("5000"))
        // nothing entered yet is not an error
        assertNull(error(null))
        assertNull(error("0"))
        assertEquals(WhitelistRequestError.BelowMinimum, error("999.99999999"))
    }

    // the memo carries the intended bond in base units: what the operator reads must be what
    // the user typed, not that with digits cut off
    @Test
    fun request_isRefused_whenItsAmountCannotBeWrittenInBaseUnits() {
        assertEquals(WhitelistRequestError.TooPrecise, error("1000.000000001"))
        assertNull(error("1000.00000001"))
        assertNull(error("1000.000000000000"))
    }

    @Test
    fun request_needsItsCostInTheWallet() {
        assertNull(error("1000", spendable = "0.12"))
        assertEquals(WhitelistRequestError.InsufficientBalance, error("1000", spendable = "0.11999999"))
    }

    @Test
    fun request_isNotSentTwice_norToANodeThatAlreadyAgreed() {
        assertEquals(WhitelistRequestError.RequestPending, error("1000", pending = true))
        assertEquals(WhitelistRequestError.AlreadyWhitelisted, error("1000", whitelisted = true))
        assertEquals(WhitelistRequestError.AlreadyWhitelisted, error("1000", whitelisted = true, pending = true))
    }

    @Test
    fun exceedsBalance_countsTheCostOfTheRequest() {
        fun exceeds(amount: String?, spendable: String) = ThorchainWhitelistRequestRules.exceedsBalance(
            amount?.let(::BigDecimal), BigDecimal(spendable), BigDecimal("0.12")
        )

        assertFalse(exceeds("1000", "1000.12"))
        assertTrue(exceeds("1000", "1000.11"))
        assertTrue(exceeds("1", "0.05"))
        assertFalse(exceeds(null, "0"))
    }

    private fun request(nodeAddress: String, status: Status, requestedAt: Long?, txId: String? = null) = WhitelistRequest(
        nodeAddress = nodeAddress,
        intendedBond = BigDecimal("1000"),
        status = status,
        requestedAt = requestedAt,
        expiresAt = null,
        txId = txId,
    )

    @Test
    fun theLatestRequestToANode_decides() {
        val requests = listOf(
            request(node, Status.Rejected, 300),
            request(node, Status.Pending, 100),
            request(otherNode, Status.Pending, 200),
        )

        assertEquals(Status.Rejected, ThorchainWhitelistRequestRules.latest(requests, node)?.status)
        assertFalse(ThorchainWhitelistRequestRules.isPending(requests, node))
        assertTrue(ThorchainWhitelistRequestRules.isPending(requests, otherNode))
        assertFalse(ThorchainWhitelistRequestRules.isPending(requests, "thor1none"))
    }

    @Test
    fun bondingPage_showsRequestsThatStillAskSomething() {
        val day = TimeUnit.DAYS.toMillis(1)
        val now = 100 * day
        val a = "thor1a"; val b = "thor1b"; val c = "thor1c"; val d = "thor1d"; val e = "thor1e"; val f = "thor1f"

        val shown = ThorchainBondRequests.shown(
            requests = listOf(
                request(a, Status.Pending, now - day),
                request(b, Status.Approved, now - 2 * day),
                request(c, Status.Bonded, now - 3 * day),
                request(d, Status.Rejected, now - 29 * day),
                request(e, Status.Rejected, now - 31 * day),
                request(f, Status.Unknown, now),
                // superseded by the newer request to the same node
                request(a, Status.Rejected, now - 5 * day),
            ),
            now = now,
        )

        assertEquals(listOf(a to Status.Pending, b to Status.Approved, d to Status.Rejected), shown.map { it.nodeAddress to it.status })
    }

    // Provider

    private class FakeApi : RunebondApi {
        var nodesCalls = 0
        var nodesListed = true
        var requestsCalls = 0
        var requests: List<RunebondApi.Request> = emptyList()
        var failure: Throwable? = null
        var config: (() -> RunebondApi.ConfigResponse)? = null
        var answerAbout: String? = null

        override suspend fun config(): RunebondApi.ConfigResponse = config?.invoke() ?: throw IOException("offline")

        override suspend fun listedNodes(): RunebondApi.ListedNodesResponse {
            nodesCalls++
            failure?.let { throw it }
            return RunebondApi.ListedNodesResponse(
                listOf(RunebondApi.Node(NODE, null, "Node", null, null, null, "100", null, 1000)).takeIf { nodesListed }
            )
        }

        override suspend fun whitelistRequests(address: String, limit: Int): RunebondApi.WhitelistRequestsResponse {
            requestsCalls++
            failure?.let { throw it }
            return RunebondApi.WhitelistRequestsResponse(answerAbout ?: address, requests)
        }

        override suspend fun rewards(address: String, churns: Int, limit: Int) =
            RunebondApi.RewardsResponse(address, RunebondApi.Totals("500000000"))

        override suspend fun rewardsByNode(address: String, churns: Int) =
            RunebondApi.RewardsByNodeResponse(address, emptyList())
    }

    private fun tooManyRequests(retryAfter: String?): HttpException {
        val raw = okhttp3.Response.Builder()
            .request(Request.Builder().url("https://integrators.runebond.com/").build())
            .protocol(Protocol.HTTP_1_1)
            .code(429)
            .message("Too Many Requests")
            .headers(retryAfter?.let { Headers.headersOf("Retry-After", it) } ?: Headers.headersOf())
            .build()

        return HttpException(Response.error<Any>("{}".toResponseBody("application/json".toMediaType()), raw))
    }

    @Test
    fun provider_keepsAnAnswerForAWhile() = runBlocking {
        var now = 1_000_000L
        val api = FakeApi()
        val provider = RunebondProvider(api) { now }

        assertEquals(1, provider.listedNodes().size)
        provider.listedNodes()
        assertEquals(1, api.nodesCalls)

        provider.listedNodes(refresh = true)
        assertEquals(2, api.nodesCalls)

        now += TimeUnit.MINUTES.toMillis(11)
        provider.listedNodes()
        assertEquals(3, api.nodesCalls)
    }

    @Test
    fun provider_usesTheFixedConfig_whenRunebondDoesNotAnswer() = runBlocking {
        assertEquals(RunebondConfig.Default, RunebondProvider(FakeApi()).config())
    }

    @Test
    fun provider_takesTheCostFromRunebond_butNeverTheAddress() = runBlocking {
        val api = FakeApi().apply { config = { RunebondApi.ConfigResponse(RunebondConfig.ADDRESS, "20000000", 10) } }

        val config = RunebondProvider(api).config()

        assertEquals(RunebondConfig.ADDRESS, config.address)
        assertAmount("0.2", config.minAmount)
        assertEquals(10, config.requestExpiryDays)
    }

    // falling back to the published values here would send the user's RUNE on an answer that
    // says RUNEBond is somewhere else: either it moved, or the answer is not RUNEBond's
    @Test
    fun provider_refusesAConfigItCannotTrust() = runBlocking {
        for (answer in listOf(
            RunebondApi.ConfigResponse(user, "10000000", 15),
            RunebondApi.ConfigResponse(RunebondConfig.ADDRESS, "5000000000", 15),
        )) {
            val provider = RunebondProvider(FakeApi().apply { config = { answer } })
            try {
                provider.config()
                fail("expected UntrustedConfig for $answer")
            } catch (expected: RunebondError.UntrustedConfig) {
                // expected
            }
        }
    }

    // checklist NET-4: "no data" is not "no nodes"
    @Test
    fun provider_doesNotTakeAnAnswerWithoutTheListForAnEmptyDirectory() = runBlocking {
        val provider = RunebondProvider(FakeApi().apply { nodesListed = false })

        try {
            provider.listedNodes()
            fail("expected InvalidResponse")
        } catch (expected: RunebondError.InvalidResponse) {
            // expected
        }
    }

    @Test
    fun provider_refusesRequestsAboutAnotherAddress() = runBlocking {
        val provider = RunebondProvider(FakeApi().apply { answerAbout = otherNode })

        try {
            provider.whitelistRequests(user, sent = emptyList())
            fail("expected InvalidResponse")
        } catch (expected: RunebondError.InvalidResponse) {
            // expected
        }
    }

    // Requests the wallet sent, from its own history

    private fun sent(nodeAddress: String, txId: String, sentAt: Long) =
        SentWhitelistRequest(nodeAddress, BigDecimal("1000"), txId, sentAt)

    @Test
    fun aSentRequest_showsAsWaiting_untilRunebondReportsIt() {
        val day = TimeUnit.DAYS.toMillis(1)
        val now = 100 * day

        val waiting = RunebondRequests.merge(emptyList(), listOf(sent(node, "abc123", now - 60_000)), now).single()
        assertEquals(Status.Pending, waiting.status)
        assertEquals(node, waiting.nodeAddress)
        assertAmount("1000", waiting.intendedBond)
        assertEquals(now - 60_000 + 15 * day, waiting.expiresAt)
        assertTrue(ThorchainWhitelistRequestRules.isPending(listOf(waiting), node))

        // RUNEBond reports the same transaction, whatever the case of its id: its record stands
        val reported = request(node, Status.Approved, now - 30_000, txId = "ABC123")
        assertEquals(
            listOf(reported),
            RunebondRequests.merge(listOf(reported), listOf(sent(node, "abc123", now - 60_000)), now)
        )
    }

    // one that never shows up at RUNEBond must not block the user until it would have expired
    @Test
    fun aSentRequestRunebondNeverReports_stopsCountingAfterADay() {
        val now = TimeUnit.DAYS.toMillis(100)
        val hour = TimeUnit.HOURS.toMillis(1)

        assertEquals(1, RunebondRequests.merge(emptyList(), listOf(sent(node, "a", now - 23 * hour)), now).size)
        assertTrue(RunebondRequests.merge(emptyList(), listOf(sent(node, "a", now - 25 * hour)), now).isEmpty())
    }

    // RUNEBond keeps one record per node with the latest request; an earlier request of the
    // wallet's is in history too and must not come back as a second, waiting one
    @Test
    fun anEarlierRequestToTheSameNode_isNotShownAgain() {
        val now = TimeUnit.DAYS.toMillis(100)
        val hour = TimeUnit.HOURS.toMillis(1)
        val reported = request(node, Status.Rejected, now - hour, txId = "second")

        val merged = RunebondRequests.merge(
            reported = listOf(reported),
            sent = listOf(sent(node, "first", now - 5 * hour), sent(node, "second", now - hour), sent(otherNode, "third", now - 2 * hour)),
            now = now,
        )

        // the other node's request is still unreported and waits; this node shows RUNEBond's record only
        assertEquals(listOf(node to Status.Rejected, otherNode to Status.Pending), merged.map { it.nodeAddress to it.status })
    }

    private fun transfer(
        hash: String,
        memo: String?,
        to: String = RunebondConfig.ADDRESS,
        from: String = user,
        status: String = "success",
    ) = Transaction(
        hash = hash,
        blockHeight = 29146663,
        timestamp = 1_798_000_000,
        type = "send",
        status = status,
        memo = memo,
        incoming = listOf(CoinTransfer(from, "THOR.RUNE", BigInteger("10000000"))),
        outgoing = listOf(CoinTransfer(to, "THOR.RUNE", BigInteger("10000000"))),
    )

    // the wallet's history is the record of a request until RUNEBond reports it
    @Test
    fun sentRequests_areTheWalletsTransfersToRunebond_withARequestMemo() {
        val memo = "TB:WHT:$node:$user:100000000000"

        val sent = RunebondRequests.sent(
            transactions = listOf(
                transfer("AA", memo),
                // still on its way: it is the reason not to send another
                transfer("BB", "TB:WHT:$otherNode:$user:250000000000", status = "pending"),
                // not requests
                transfer("CC", "thanks"),
                transfer("DD", memo, to = otherNode),
                transfer("EE", memo, from = otherNode),
                transfer("FF", memo, status = "failed"),
                transfer("GG", null),
            ),
            walletAddress = user,
            decimals = 8,
        )

        assertEquals(listOf("AA" to node, "BB" to otherNode), sent.map { it.txId to it.nodeAddress })
        assertAmount("1000", sent[0].intendedBond)
        assertAmount("2500", sent[1].intendedBond)
        assertEquals(1_798_000_000_000L, sent[0].sentAt)
    }

    @Test
    fun requestMemo_isBuiltFromAnExactAmountOnly() {
        fun memo(amount: String?) = ThorchainWhitelistRequestRules.memo(amount?.let(::BigDecimal), node, user, 8)

        assertEquals("TB:WHT:$node:$user:100000000000", memo("1000"))
        assertEquals("TB:WHT:$node:$user:1", memo("0.00000001"))
        assertNull(memo("0"))
        assertNull(memo(null))
        // digits below a base unit are not cut off to make it fit
        assertNull(memo("1000.000000001"))
    }

    @Test
    fun provider_addsTheWalletsOwnRequests_toWhatRunebondReports() = runBlocking {
        var now = TimeUnit.DAYS.toMillis(100)
        val api = FakeApi()
        val provider = RunebondProvider(api) { now }
        val history = listOf(sent(node, "abc123", now - 60_000))

        assertEquals(listOf(Status.Pending), provider.whitelistRequests(user, history).map { it.status })
        // it is this wallet's history: nothing is kept in the provider for another address to see
        assertTrue(provider.whitelistRequests(otherNode, sent = emptyList()).isEmpty())

        api.requests = listOf(
            RunebondApi.Request(1, node, user, "100000000000", "0", "approved", "2026-12-15T21:50:29.386Z", "ABC123", null)
        )
        assertEquals(listOf(Status.Approved), provider.whitelistRequests(user, history, refresh = true).map { it.status })
    }

    @Test
    fun provider_stopsAsking_whileRunebondLimitsTheKey() = runBlocking {
        var now = 1_000_000L
        val api = FakeApi()
        val provider = RunebondProvider(api) { now }
        provider.listedNodes()

        api.failure = tooManyRequests(retryAfter = "120")
        // the answer it has is better than none
        assertEquals(1, provider.listedNodes(refresh = true).size)
        assertEquals(2, api.nodesCalls)

        // nothing is asked until the wait is over, about anything
        provider.listedNodes(refresh = true)
        assertEquals(2, api.nodesCalls)
        try {
            provider.whitelistRequests(user, sent = emptyList())
            fail("expected RateLimited")
        } catch (expected: RunebondError.RateLimited) {
            assertEquals(0, api.requestsCalls)
        }

        api.failure = null
        now += TimeUnit.SECONDS.toMillis(121)
        provider.listedNodes(refresh = true)
        assertEquals(3, api.nodesCalls)
    }

    @Test
    fun provider_passesOtherFailuresOn() = runBlocking {
        val api = FakeApi().apply { failure = IOException("offline") }
        val provider = RunebondProvider(api)

        try {
            provider.listedNodes()
            fail("expected IOException")
        } catch (error: IOException) {
            assertEquals("offline", error.message)
        }
    }
}
