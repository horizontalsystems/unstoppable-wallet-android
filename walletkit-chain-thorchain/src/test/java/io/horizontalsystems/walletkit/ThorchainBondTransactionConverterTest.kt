package io.horizontalsystems.walletkit

import io.horizontalsystems.marketkit.models.Blockchain
import io.horizontalsystems.marketkit.models.BlockchainType
import io.horizontalsystems.marketkit.models.Coin
import io.horizontalsystems.marketkit.models.Token
import io.horizontalsystems.marketkit.models.TokenQuery
import io.horizontalsystems.marketkit.models.TokenType
import io.horizontalsystems.thorchainkit.models.CoinTransfer
import io.horizontalsystems.thorchainkit.models.Transaction
import io.horizontalsystems.thorchainkit.network.Network
import io.horizontalsystems.walletkit.core.ICoinManager
import io.horizontalsystems.walletkit.core.adapters.ThorchainTransactionConverter
import io.horizontalsystems.walletkit.entities.Account
import io.horizontalsystems.walletkit.entities.AccountOrigin
import io.horizontalsystems.walletkit.entities.AccountType
import io.horizontalsystems.walletkit.entities.transactionrecords.thorchain.ThorchainBondTransactionRecord
import io.horizontalsystems.walletkit.entities.transactionrecords.thorchain.ThorchainBondTransactionRecord.Direction
import io.horizontalsystems.walletkit.entities.transactionrecords.thorchain.ThorchainOutgoingTransactionRecord
import io.horizontalsystems.walletkit.modules.transactions.TransactionSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.math.BigInteger

// The transactions below have the shape the kit stores for real mainnet Midgard actions
// of thor1gldel9ltf7tlmfrtuual8f05z20ds00kwpmr7a.
class ThorchainBondTransactionConverterTest {

    private val user = "thor1gldel9ltf7tlmfrtuual8f05z20ds00kwpmr7a"
    private val bondModule = "thor17gw75axcnr8747pkanye45pnrwk7p9c3cqncsv"
    private val node = "thor1wd59r6pn0fdaxpu2vcgjypfzr9qh34rhml07ns"

    private val blockchain = Blockchain(BlockchainType.Thorchain, "THORChain", null)
    private val rune = Token(Coin("thorchain", "THORChain", "RUNE"), blockchain, TokenType.Native, 8)
    private val source = TransactionSource(
        blockchain,
        Account("id", "name", AccountType.Mnemonic(listOf("word"), ""), AccountOrigin.Created, 0),
        null
    )

    private val converter = ThorchainTransactionConverter(
        coinManager = object : ICoinManager {
            override fun getToken(query: TokenQuery): Token? = null
        },
        source = source,
        userAddress = user,
        baseToken = rune,
        blockchainType = BlockchainType.Thorchain,
        network = Network.Mainnet,
    )

    private fun transaction(
        type: String,
        memo: String?,
        incoming: List<CoinTransfer>,
        outgoing: List<CoinTransfer>,
        status: String = "success",
    ) = Transaction(
        hash = "3E3A53562C42B360D70749099FD8D10146736BC59C3A01BD124780C26E5466B6",
        blockHeight = 20222318,
        timestamp = 1741724296,
        type = type,
        status = status,
        memo = memo,
        incoming = incoming,
        outgoing = outgoing,
    )

    private fun rune(address: String, amount: String) = CoinTransfer(address, "THOR.RUNE", BigInteger(amount))

    @Test
    fun bond_isOneBondRecord_notASend() {
        val records = converter.convert(
            transaction(
                type = "bond",
                memo = "BOND:$node",
                incoming = listOf(rune(user, "31300000000000")),
                outgoing = listOf(rune(bondModule, "31300000000000")),
            )
        )

        assertEquals(1, records.size)
        val record = records.single() as ThorchainBondTransactionRecord
        assertEquals(Direction.Bond, record.direction)
        assertEquals(node, record.nodeAddress)
        assertEquals(0, BigDecimal("313000").compareTo(record.value.decimalValue))
        assertEquals("thorchain", record.value.coinUid)
        assertFalse(record.failed)
    }

    // Midgard puts no coins on the user's side of an unbond, and names the bond module, not
    // the user, on the side that carries the returned amount
    @Test
    fun unbond_takesTheReturnedAmountFromTheOutgoingSide() {
        val records = converter.convert(
            transaction(
                type = "unbond",
                memo = "UNBOND:$node:10000000000000",
                incoming = emptyList(),
                outgoing = listOf(rune(bondModule, "10000000000000")),
            )
        )

        val record = records.single() as ThorchainBondTransactionRecord
        assertEquals(Direction.Unbond, record.direction)
        assertEquals(node, record.nodeAddress)
        assertEquals(0, BigDecimal("100000").compareTo(record.value.decimalValue))
    }

    // "unbond everything" asks for 0; what came back is the amount to show
    @Test
    fun unbondAll_showsWhatWasReturned() {
        val records = converter.convert(
            transaction(
                type = "unbond",
                memo = "UNBOND:$node:0",
                incoming = emptyList(),
                outgoing = listOf(rune(bondModule, "59573523")),
            )
        )

        val record = records.single() as ThorchainBondTransactionRecord
        assertEquals(0, BigDecimal("0.59573523").compareTo(record.value.decimalValue))
    }

    @Test
    fun failedBond_staysABondAndIsMarkedFailed() {
        val records = converter.convert(
            transaction(
                type = "failed",
                status = "failed",
                memo = "BOND:$node",
                incoming = listOf(rune(user, "150000000")),
                outgoing = emptyList(),
            )
        )

        val record = records.single() as ThorchainBondTransactionRecord
        assertEquals(Direction.Bond, record.direction)
        assertTrue(record.failed)
        assertEquals(0, BigDecimal("1.5").compareTo(record.value.decimalValue))
    }

    // nothing came back: the row shows the amount that was asked for
    @Test
    fun failedUnbond_showsTheRequestedAmount() {
        val records = converter.convert(
            transaction(
                type = "failed",
                status = "failed",
                memo = "UNBOND:$node:10000000000000",
                incoming = emptyList(),
                outgoing = emptyList(),
            )
        )

        val record = records.single() as ThorchainBondTransactionRecord
        assertEquals(Direction.Unbond, record.direction)
        assertTrue(record.failed)
        assertEquals(0, BigDecimal("100000").compareTo(record.value.decimalValue))
    }

    // Midgard lists a bond under the node's address too: for a wallet that IS the node,
    // another provider's bond arrives with none of the wallet's RUNE in it
    @Test
    fun bondByAnotherProviderToThisWalletsNode_isNotThisWalletsTransaction() {
        val records = converter.convert(
            transaction(
                type = "bond",
                memo = "BOND:$user",
                incoming = listOf(rune("thor1t5yhq64lxsaejgwfm26wyada9r2k5n6kvazfap", "100000000")),
                outgoing = listOf(rune(bondModule, "100000000")),
            )
        )

        assertTrue(records.isEmpty())
    }

    // recorded by the kit when the bond is broadcast, before Midgard reports it
    @Test
    fun bondJustSent_isAPendingBondRecord() {
        val records = converter.convert(
            Transaction.sent(
                hash = "487A3B122985CB6B1E5940F0CF9D57DBE11E3532AF1025A3FF603C5DDD036571",
                timestamp = 1797421515,
                type = "bond",
                memo = "BOND:$node",
                incoming = listOf(rune(user, "100000000")),
                outgoing = emptyList(),
            )
        )

        val record = records.single() as ThorchainBondTransactionRecord
        assertEquals(Direction.Bond, record.direction)
        assertEquals(null, record.blockHeight)
        assertFalse(record.failed)
        assertEquals(0, BigDecimal.ONE.compareTo(record.value.decimalValue))
    }

    // "unbond everything" asks for 0; the kit records the bond it expects back, so the
    // pending row does not read as nothing returned
    @Test
    fun unbondAllJustSent_showsTheExpectedAmount() {
        val records = converter.convert(
            Transaction.sent(
                hash = "734BA0C086D64BDD147F9D6729E06DB5BF5A1B3F4C3C524E88F8200B38C529DD",
                timestamp = 1797424300,
                type = "unbond",
                memo = "UNBOND:$node:0",
                incoming = emptyList(),
                outgoing = listOf(rune(node, "100000000")),
            )
        )

        val record = records.single() as ThorchainBondTransactionRecord
        assertEquals(Direction.Unbond, record.direction)
        assertEquals(null, record.blockHeight)
        assertEquals(0, BigDecimal.ONE.compareTo(record.value.decimalValue))
    }

    // a memo is free text on a plain transfer: only the action type makes it a bond
    @Test
    fun sendWithBondLookingMemo_staysASend() {
        val records = converter.convert(
            transaction(
                type = "send",
                memo = "BOND:$node",
                incoming = listOf(rune(user, "100000000")),
                outgoing = listOf(rune(node, "100000000")),
            )
        )

        assertTrue(records.single() is ThorchainOutgoingTransactionRecord)
    }

    @Test
    fun ordinarySend_isUnchanged() {
        val records = converter.convert(
            transaction(
                type = "send",
                memo = "hello",
                incoming = listOf(rune(user, "100000000")),
                outgoing = listOf(rune(node, "100000000")),
            )
        )

        val record = records.single() as ThorchainOutgoingTransactionRecord
        assertEquals(node, record.to)
    }

    // Whitelist requests

    private val runebond = "thor1xazgmh7sv0p393t9ntj6q9p52ahycc8jjlaap9"

    @Test
    fun whitelistRequest_isASend_markedAsARequest() {
        val record = converter.convert(
            transaction(
                type = "send",
                memo = "TB:WHT:$node:$user:100000000000",
                incoming = listOf(rune(user, "10000000")),
                outgoing = listOf(rune(runebond, "10000000")),
            )
        ).single() as ThorchainOutgoingTransactionRecord

        assertTrue(record.whitelistRequest)
        assertEquals(runebond, record.to)
        assertEquals(0, BigDecimal("-0.1").compareTo(record.value.decimalValue))
    }

    // the memo is free text and the address is anyone's to send to: it takes both
    @Test
    fun aSendIsNotARequest_withoutTheMemoOrToAnotherAddress() {
        val toRunebond = converter.convert(
            transaction(
                type = "send",
                memo = "thanks",
                incoming = listOf(rune(user, "10000000")),
                outgoing = listOf(rune(runebond, "10000000")),
            )
        ).single() as ThorchainOutgoingTransactionRecord
        val withMemo = converter.convert(
            transaction(
                type = "send",
                memo = "TB:WHT:$node:$user:100000000000",
                incoming = listOf(rune(user, "10000000")),
                outgoing = listOf(rune(node, "10000000")),
            )
        ).single() as ThorchainOutgoingTransactionRecord

        assertFalse(toRunebond.whitelistRequest)
        assertFalse(withMemo.whitelistRequest)
    }

    // Mainnet tx B0717583FA…: a node operator returns a provider's whole bond. Midgard lists
    // it under the operator's address with the amount that went to the provider.
    @Test
    fun unbondAnOperatorMadeForAnotherProvider_namesWhereTheRuneWent() {
        val provider = "thor12mpnw4stg9fw8yngs3rpzzc6zdprepev3e0346"

        val record = converter.convert(
            transaction(
                type = "unbond",
                memo = "UNBOND:$node:0:$provider",
                incoming = emptyList(),
                outgoing = listOf(rune(bondModule, "6774236")),
            )
        ).single() as ThorchainBondTransactionRecord

        assertEquals(Direction.Unbond, record.direction)
        assertEquals(provider, record.recipient)
        assertEquals(0, BigDecimal("0.06774236").compareTo(record.value.decimalValue))
    }

    // the same memo form naming the wallet itself is an unbond of its own bond
    @Test
    fun unbondNamingTheWalletItself_isItsOwn() {
        val record = converter.convert(
            transaction(
                type = "unbond",
                memo = "UNBOND:$node:2115591440:${user.uppercase()}",
                incoming = emptyList(),
                outgoing = listOf(rune(bondModule, "2115591440")),
            )
        ).single() as ThorchainBondTransactionRecord

        assertNull(record.recipient)
    }

    // an operator's bond that whitelists a provider is the operator's own RUNE
    @Test
    fun bondThatNamesAProvider_isStillTheWalletsOwnBond() {
        val record = converter.convert(
            transaction(
                type = "bond",
                memo = "BOND:$node:thor1m24nuaxr5g42qec3mc73ucdk7zwf9qsrmkjhx6:500",
                incoming = listOf(rune(user, "100000000")),
                outgoing = listOf(rune(bondModule, "100000000")),
            )
        ).single() as ThorchainBondTransactionRecord

        assertEquals(Direction.Bond, record.direction)
        assertNull(record.recipient)
    }

    // Maya action at height 19195939. Its memo is UNBOND:<asset>:<liquidity units>:<node>, and
    // Midgard reports the units as "MAYA.CACAO" leaving for the bond module. The wallet paid
    // 0.1 CACAO and received no CACAO.
    @Test
    fun mayaUnbondOfLiquidityUnits_isNotARuneStyleBond() {
        val mayaUser = "maya1gldel9ltf7tlmfrtuual8f05z20ds00k38zzj0"
        val mayaBlockchain = Blockchain(BlockchainType.Mayachain, "Maya Protocol", null)
        val cacao = Token(Coin("cacao", "Maya Protocol", "CACAO"), mayaBlockchain, TokenType.Native, 10)
        val mayaConverter = ThorchainTransactionConverter(
            coinManager = object : ICoinManager {
                override fun getToken(query: TokenQuery): Token? = null
            },
            source = TransactionSource(mayaBlockchain, source.account, null),
            userAddress = mayaUser,
            baseToken = cacao,
            blockchainType = BlockchainType.Mayachain,
            network = Network.MayaMainnet,
        )

        val records = mayaConverter.convert(
            transaction(
                type = "unbond",
                memo = "UNBOND:BTC.BTC:455300000000000:maya1hv34rnqhh9nv0cqpfglaq7j77d6a72jca573sz",
                incoming = listOf(CoinTransfer(mayaUser, "MAYA.CACAO", BigInteger("1000000000"))),
                outgoing = listOf(
                    CoinTransfer("maya17gw75axcnr8747pkanye45pnrwk7p9c3chd5xu", "MAYA.CACAO", BigInteger("455300000000000"))
                ),
            )
        )

        val record = records.single() as ThorchainOutgoingTransactionRecord
        assertEquals(0, BigDecimal("-0.1").compareTo(record.value.decimalValue))
    }
}
