package io.horizontalsystems.walletkit.modules.prepaidlinks

/** Bech32m (BIP-350), the encoding of a ZIP 324 prepaid link key. */
object Bech32m {

    private const val CHARSET = "qpzry9x8gf2tvdw0s3jn54khce6mua7l"
    private const val BECH32M_CONST = 0x2bc830a3
    private const val MAX_LENGTH = 90
    private const val CHECKSUM_LENGTH = 6
    private const val SEPARATOR = '1'
    private const val MIN_HRP_CHAR = 33
    private const val MAX_HRP_CHAR = 126
    private val generator = intArrayOf(0x3b6a57b2, 0x26508e6d, 0x1ea119fa, 0x3d4233dd, 0x2a1462b3)

    /** Encodes [data] bytes under [hrp]. */
    fun encode(hrp: String, data: ByteArray): String = encodeWords(hrp, convertBits(data, 8, 5, pad = true)!!)

    /** The hrp and bytes of [text], or null when it is not valid bech32m of whole bytes. */
    fun decode(text: String): Pair<String, ByteArray>? {
        val (hrp, words) = decodeWords(text) ?: return null
        return convertBits(words, 5, 8, pad = false)?.let { bytes -> hrp to ByteArray(bytes.size) { bytes[it].toByte() } }
    }

    fun encodeWords(hrp: String, words: IntArray): String {
        val lowerHrp = hrp.lowercase()
        val checksum = checksum(lowerHrp, words)
        return buildString {
            append(lowerHrp)
            append(SEPARATOR)
            (words + checksum).forEach { append(CHARSET[it]) }
        }
    }

    /** The hrp and 5-bit words of [text], or null when it is not valid bech32m. */
    fun decodeWords(text: String): Pair<String, IntArray>? {
        val separator = text.lastIndexOf(SEPARATOR)
        val valid = text.length <= MAX_LENGTH &&
            (text == text.lowercase() || text == text.uppercase()) &&
            text.all { it.code in MIN_HRP_CHAR..MAX_HRP_CHAR } &&
            separator >= 1 && text.length - separator - 1 >= CHECKSUM_LENGTH
        val lower = text.lowercase()
        val values = lower.substring(separator + 1).map { CHARSET.indexOf(it) }
        val hrp = lower.take(separator.coerceAtLeast(0))
        val checks = valid && values.none { it < 0 } &&
            polymod(expandHrp(hrp) + values.toIntArray()) == BECH32M_CONST
        return if (checks) hrp to values.dropLast(CHECKSUM_LENGTH).toIntArray() else null
    }

    private fun checksum(hrp: String, words: IntArray): IntArray {
        val mod = polymod(expandHrp(hrp) + words + IntArray(CHECKSUM_LENGTH)) xor BECH32M_CONST
        return IntArray(CHECKSUM_LENGTH) { (mod shr (5 * (CHECKSUM_LENGTH - 1 - it))) and 31 }
    }

    private fun expandHrp(hrp: String): IntArray =
        hrp.map { it.code shr 5 }.toIntArray() + 0 + hrp.map { it.code and 31 }.toIntArray()

    private fun polymod(values: IntArray): Int {
        var chk = 1
        for (value in values) {
            val top = chk ushr 25
            chk = ((chk and 0x1ffffff) shl 5) xor value
            generator.forEachIndexed { i, g -> if ((top shr i) and 1 == 1) chk = chk xor g }
        }
        return chk
    }

    private fun convertBits(data: ByteArray, from: Int, to: Int, pad: Boolean): IntArray? =
        convertBits(IntArray(data.size) { data[it].toInt() and 0xff }, from, to, pad)

    private fun convertBits(data: IntArray, from: Int, to: Int, pad: Boolean): IntArray? {
        var acc = 0
        var bits = 0
        val maxValue = (1 shl to) - 1
        val maxAcc = (1 shl (from + to - 1)) - 1
        val out = mutableListOf<Int>()
        for (value in data) {
            acc = ((acc shl from) or value) and maxAcc
            bits += from
            while (bits >= to) {
                bits -= to
                out += (acc shr bits) and maxValue
            }
        }
        val leftover = (acc shl (to - bits)) and maxValue
        return when {
            pad -> (if (bits > 0) out + leftover else out).toIntArray()
            bits >= from || leftover != 0 -> null
            else -> out.toIntArray()
        }
    }
}
