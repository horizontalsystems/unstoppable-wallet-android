package io.horizontalsystems.walletkit.core.signing

/** The `S...` form of an ed25519 private key (SEP-23): base32 of a version byte, the 32-byte key and a CRC16-XMODEM checksum. */
internal object StellarSecretSeed {
    private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"
    private const val VERSION_BYTE = 18 shl 3
    private const val LENGTH = 56
    private const val DECODED_SIZE = 35
    private const val PAYLOAD_SIZE = 33

    /** `null` when [string] is not a valid secret seed. */
    fun decode(string: String): ByteArray? {
        val bytes = base32(string)?.takeIf { it.size == DECODED_SIZE && it[0] == VERSION_BYTE } ?: return null
        val checksum = crc16(bytes.subList(0, PAYLOAD_SIZE))
        val checksumMatches = bytes[PAYLOAD_SIZE] == checksum and 0xFF && bytes[PAYLOAD_SIZE + 1] == checksum shr 8

        return if (checksumMatches) ByteArray(PAYLOAD_SIZE - 1) { bytes[it + 1].toByte() } else null
    }

    private fun base32(string: String): List<Int>? {
        if (string.length != LENGTH || string.any { it !in ALPHABET }) return null

        val bytes = ArrayList<Int>(DECODED_SIZE)
        var buffer = 0
        var bitCount = 0

        for (character in string) {
            buffer = (buffer shl 5 or ALPHABET.indexOf(character)) and 0xFFFF
            bitCount += 5

            if (bitCount >= 8) {
                bitCount -= 8
                bytes.add(buffer shr bitCount and 0xFF)
            }
        }

        return bytes
    }

    private fun crc16(bytes: List<Int>): Int = bytes.fold(0) { acc, byte ->
        var crc = acc xor (byte shl 8)
        repeat(8) {
            crc = if (crc and 0x8000 != 0) (crc shl 1 xor 0x1021) else crc shl 1
            crc = crc and 0xFFFF
        }
        crc
    }
}
