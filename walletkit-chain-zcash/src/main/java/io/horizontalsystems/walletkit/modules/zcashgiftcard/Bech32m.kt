package io.horizontalsystems.walletkit.modules.zcashgiftcard

import java.util.Locale

/**
 * Bech32m (BIP 350), used here only to check the `zgift1…` key of a ZIP 324 link before any
 * wallet is opened for it. The Zcash SDK decodes the key again when it redeems the link.
 */
internal object Bech32m {
    private const val CHARSET = "qpzry9x8gf2tvdw0s3jn54khce6mua7l"
    private const val BECH32M_CONST = 0x2bc830a3
    private const val CHECKSUM_LENGTH = 6
    private const val MAX_LENGTH = 90
    private val GENERATOR = intArrayOf(0x3b6a57b2, 0x26508e6d, 0x1ea119fa, 0x3d4233dd, 0x2a1462b3)

    fun encode(hrp: String, data: ByteArray): String {
        val values = convertBits(data, 8, 5, pad = true) ?: error("unreachable: padding allowed")
        val mod = polymod(expand(hrp) + values + List(CHECKSUM_LENGTH) { 0 }) xor BECH32M_CONST
        val checksum = List(CHECKSUM_LENGTH) { (mod shr (5 * (5 - it))) and 31 }
        return hrp + "1" + (values + checksum).joinToString("") { CHARSET[it].toString() }
    }

    /** The human-readable part and the bytes, or null for anything that is not valid Bech32m. */
    fun decode(text: String): Pair<String, ByteArray>? {
        val lower = text.lowercase(Locale.ROOT)
        val sep = lower.lastIndexOf('1')
        val wellFormed = (text == lower || text == text.uppercase(Locale.ROOT)) && text.length <= MAX_LENGTH &&
            sep >= 1 && lower.length - sep - 1 >= CHECKSUM_LENGTH && lower.all { it.code in 33..126 }
        val hrp = lower.take(sep.coerceAtLeast(0))
        val values = if (wellFormed) lower.substring(sep + 1).map { CHARSET.indexOf(it) } else emptyList()
        val checked = wellFormed && values.none { it < 0 } && polymod(expand(hrp) + values) == BECH32M_CONST
        val data = values.dropLast(CHECKSUM_LENGTH)
        val bytes = if (checked) convertBits(ByteArray(data.size) { data[it].toByte() }, 5, 8, pad = false) else null
        return bytes?.let { list -> hrp to ByteArray(list.size) { list[it].toByte() } }
    }

    private fun expand(hrp: String): List<Int> =
        hrp.map { it.code shr 5 } + 0 + hrp.map { it.code and 31 }

    private fun polymod(values: List<Int>): Int {
        var chk = 1
        for (v in values) {
            val top = chk ushr 25
            chk = ((chk and 0x1ffffff) shl 5) xor v
            for (i in 0 until 5) if ((top shr i) and 1 == 1) chk = chk xor GENERATOR[i]
        }
        return chk
    }

    /** Regroups bits; null when unpadded input leaves non-zero or too many padding bits. */
    private fun convertBits(data: ByteArray, from: Int, to: Int, pad: Boolean): List<Int>? {
        var acc = 0
        var bits = 0
        val out = mutableListOf<Int>()
        val maxv = (1 shl to) - 1
        for (b in data) {
            acc = (acc shl from) or (b.toInt() and 0xff)
            bits += from
            while (bits >= to) {
                bits -= to
                out.add((acc shr bits) and maxv)
            }
        }
        val leftover = (acc shl (to - bits)) and maxv
        if (pad && bits > 0) out.add(leftover)
        val badPadding = !pad && (bits >= from || leftover != 0)
        return out.takeUnless { badPadding }
    }
}
