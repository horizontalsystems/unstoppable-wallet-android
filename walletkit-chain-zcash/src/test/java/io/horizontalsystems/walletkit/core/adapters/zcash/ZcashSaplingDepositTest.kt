package io.horizontalsystems.walletkit.core.adapters.zcash

import cash.z.ecc.android.sdk.type.AddressType
import cash.z.wallet.sdk.internal.ffi.ProposalOuterClass.ChangeValue
import cash.z.wallet.sdk.internal.ffi.ProposalOuterClass.FeeRule
import cash.z.wallet.sdk.internal.ffi.ProposalOuterClass.PaymentOutputPool
import cash.z.wallet.sdk.internal.ffi.ProposalOuterClass.Proposal
import cash.z.wallet.sdk.internal.ffi.ProposalOuterClass.ProposalStep
import cash.z.wallet.sdk.internal.ffi.ProposalOuterClass.ProposedInput
import cash.z.wallet.sdk.internal.ffi.ProposalOuterClass.ReceivedOutput
import cash.z.wallet.sdk.internal.ffi.ProposalOuterClass.TransactionBalance
import cash.z.wallet.sdk.internal.ffi.ProposalOuterClass.ValuePool
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private const val NU8_HEIGHT = 3_685_000L

class ZcashSaplingDepositTest {

    // as the SDK answers: the block after the tip is the one a new transaction lands in
    private val isNu8ActiveAfter: suspend (Long) -> Boolean = { it + 1 >= NU8_HEIGHT }

    private fun closedFor(recipient: AddressType, tip: Long?) = runBlocking {
        saplingDepositsClosedFor(recipient = recipient, tip = tip, isNu8ActiveAfter = isNu8ActiveAfter)
    }

    private fun closedFor(proposal: ByteArray, tip: Long?) = runBlocking {
        saplingDepositsClosedForProposal(encoded = proposal, tip = tip, isNu8ActiveAfter = isNu8ActiveAfter)
    }

    // These bytes are built with the SDK's own generated message, not recorded from a proposal
    // the SDK made: they show that the wallet reads the format, not what the SDK puts into it
    // for a given address. That is checked on a device.
    private fun proposal(
        paymentPool: ValuePool,
        inputPool: ValuePool = ValuePool.Orchard,
        changePool: ValuePool = ValuePool.Orchard,
    ): ByteArray = Proposal.newBuilder()
        .setProtoVersion(1)
        .setFeeRule(FeeRule.Zip317)
        .setMinTargetHeight(NU8_HEIGHT.toInt())
        .addSteps(
            ProposalStep.newBuilder()
                .setTransactionRequest("zcash:address?amount=1")
                .addPaymentOutputPools(
                    PaymentOutputPool.newBuilder().setPaymentIndex(0).setValuePool(paymentPool)
                )
                .addInputs(
                    ProposedInput.newBuilder().setReceivedOutput(
                        ReceivedOutput.newBuilder().setValuePool(inputPool).setIndex(0).setValue(200_000_000)
                    )
                )
                .setBalance(
                    TransactionBalance.newBuilder()
                        .addProposedChange(ChangeValue.newBuilder().setValue(99_990_000).setValuePool(changePool))
                        .setFeeRequired(10_000)
                )
        )
        .build()
        .toByteArray()

    @Test
    fun `a Sapling address is refused from the block that activates NU8`() {
        assertFalse(closedFor(AddressType.Shielded, tip = NU8_HEIGHT - 2))
        // the next block is the activation block: a payment made now would be mined under NU8
        assertTrue(closedFor(AddressType.Shielded, tip = NU8_HEIGHT - 1))
        assertTrue(closedFor(AddressType.Shielded, tip = NU8_HEIGHT))
    }

    @Test
    fun `a unified address is not judged by its type`() {
        // the SDK cannot say whether it has an Orchard receiver; its proposal is judged instead
        assertFalse(closedFor(AddressType.Unified, tip = NU8_HEIGHT))
    }

    @Test
    fun `transparent and invalid recipients are never refused for Sapling`() {
        assertFalse(closedFor(AddressType.Transparent, tip = NU8_HEIGHT))
        assertFalse(closedFor(AddressType.Tex, tip = NU8_HEIGHT))
        assertFalse(closedFor(AddressType.Invalid("not an address"), tip = NU8_HEIGHT))
    }

    @Test
    fun `nothing is refused while the wallet does not know the chain tip`() {
        assertFalse(closedFor(AddressType.Shielded, tip = null))
        assertFalse(closedFor(proposal(paymentPool = ValuePool.Sapling), tip = null))
    }

    @Test
    fun `a proposal that pays into Sapling is refused from the block that activates NU8`() {
        val paysSapling = proposal(paymentPool = ValuePool.Sapling)

        assertFalse(closedFor(paysSapling, tip = NU8_HEIGHT - 2))
        assertTrue(closedFor(paysSapling, tip = NU8_HEIGHT - 1))
        assertTrue(closedFor(paysSapling, tip = NU8_HEIGHT))
    }

    @Test
    fun `a proposal that pays into another pool passes`() {
        assertFalse(closedFor(proposal(paymentPool = ValuePool.Orchard), tip = NU8_HEIGHT))
        assertFalse(closedFor(proposal(paymentPool = ValuePool.Ironwood), tip = NU8_HEIGHT))
        assertFalse(closedFor(proposal(paymentPool = ValuePool.Transparent), tip = NU8_HEIGHT))
    }

    @Test
    fun `Sapling among the inputs or the change alone does not refuse a proposal`() {
        assertFalse(
            closedFor(proposal(paymentPool = ValuePool.Orchard, inputPool = ValuePool.Sapling), tip = NU8_HEIGHT)
        )
        assertFalse(
            closedFor(proposal(paymentPool = ValuePool.Orchard, changePool = ValuePool.Sapling), tip = NU8_HEIGHT)
        )
    }

    @Test
    fun `a proposal that cannot be read refuses nothing`() {
        assertFalse(closedFor(byteArrayOf(0x0a, 0x7f, 0x01), tip = NU8_HEIGHT))
        assertFalse(ZcashProposalPools.paysIntoSapling(ByteArray(0)))
    }
}
