package io.horizontalsystems.walletkit.core.signing

import io.horizontalsystems.hdwalletkit.ECKey
import org.bouncycastle.crypto.digests.SHA256Digest
import org.bouncycastle.crypto.params.ECPrivateKeyParameters
import org.bouncycastle.crypto.signers.ECDSASigner
import org.bouncycastle.crypto.signers.HMacDSAKCalculator
import org.bouncycastle.math.ec.ECAlgorithms
import org.bouncycastle.math.ec.ECPoint
import org.bouncycastle.math.ec.FixedPointCombMultiplier
import java.math.BigInteger

/** secp256k1 on 32-byte keys and digests. `walletkit` does not depend on a kit that has it. */
internal object Secp256k1 {
    private const val SIZE = 32
    private const val EVEN_PREFIX: Byte = 2
    private const val ODD_PREFIX: Byte = 3
    private val params = ECKey.ecParams
    private val order: BigInteger = params.n

    fun isValidPrivateKey(key: ByteArray): Boolean {
        if (key.size != SIZE) return false
        val scalar = BigInteger(1, key)
        return scalar.signum() > 0 && scalar < order
    }

    /** Compressed, and a point of the curve other than the one at infinity. */
    fun isValidPublicKey(key: ByteArray): Boolean {
        if (key.size != SIZE + 1 || key[0] != EVEN_PREFIX && key[0] != ODD_PREFIX) return false
        return runCatching { params.curve.decodePoint(key) }.getOrNull()?.let { !it.isInfinity && it.isValid } ?: false
    }

    fun publicKey(privateKey: ByteArray, compressed: Boolean = true): ByteArray =
        FixedPointCombMultiplier().multiply(params.g, BigInteger(1, privateKey)).getEncoded(compressed)

    /** 64 bytes `r | s`: deterministic (RFC 6979) and with a low `s`. */
    fun signCompact(digest: ByteArray, privateKey: ByteArray): ByteArray {
        val (r, s) = sign(digest, privateKey)
        return r.toFixedBytes() + s.toFixedBytes()
    }

    /** 65 bytes `r | s | recovery id`, the id being 0 or 1. */
    fun signRecoverable(digest: ByteArray, privateKey: ByteArray): ByteArray {
        val (r, s) = sign(digest, privateKey)
        val publicKey = publicKey(privateKey, compressed = false)

        val recoveryId = (0..1).firstOrNull { recover(it, r, s, digest)?.getEncoded(false).contentEquals(publicKey) }
            ?: error("No recovery id below 2 recovers the public key")

        return r.toFixedBytes() + s.toFixedBytes() + recoveryId.toByte()
    }

    /** The uncompressed public key a recoverable signature was made with, `null` when it has none. */
    fun recoverPublicKey(signature: ByteArray, digest: ByteArray): ByteArray? {
        val r = BigInteger(1, signature.copyOfRange(0, SIZE))
        val s = BigInteger(1, signature.copyOfRange(SIZE, 2 * SIZE))
        return recover(signature[2 * SIZE].toInt(), r, s, digest)?.getEncoded(false)
    }

    private fun sign(digest: ByteArray, privateKey: ByteArray): Pair<BigInteger, BigInteger> {
        val signer = ECDSASigner(HMacDSAKCalculator(SHA256Digest()))
        signer.init(true, ECPrivateKeyParameters(BigInteger(1, privateKey), params))
        val (r, s) = signer.generateSignature(digest)

        return r to if (s > ECKey.HALF_CURVE_ORDER) order - s else s
    }

    // SEC 1, 4.1.6, for the two candidates whose x coordinate is r itself
    private fun recover(recoveryId: Int, r: BigInteger, s: BigInteger, digest: ByteArray): ECPoint? {
        val point = if (recoveryId in 0..1 && isScalar(r) && isScalar(s)) pointWithX(r, recoveryId) else null

        return point?.let {
            val rInverse = r.modInverse(order)
            val u1 = BigInteger(1, digest).negate().mod(order).multiply(rInverse).mod(order)
            val u2 = s.multiply(rInverse).mod(order)

            ECAlgorithms.sumOfTwoMultiplies(params.g, u1, it, u2).takeUnless { sum -> sum.isInfinity }
        }
    }

    private fun isScalar(value: BigInteger) = value.signum() > 0 && value < order

    /** `null` when [x] is not the x coordinate of a point. */
    private fun pointWithX(x: BigInteger, parity: Int): ECPoint? =
        runCatching { params.curve.decodePoint(byteArrayOf((2 + parity).toByte()) + x.toFixedBytes()) }.getOrNull()

    fun BigInteger.toFixedBytes(): ByteArray {
        val raw = toByteArray()
        return when {
            raw.size == SIZE -> raw
            raw.size > SIZE -> raw.copyOfRange(raw.size - SIZE, raw.size)
            else -> ByteArray(SIZE - raw.size) + raw
        }
    }
}
