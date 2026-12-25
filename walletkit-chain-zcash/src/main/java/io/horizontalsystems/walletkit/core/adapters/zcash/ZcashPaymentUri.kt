package io.horizontalsystems.walletkit.core.adapters.zcash

import java.util.Base64

/**
 * The ZIP 321 payment request for [outputs], which the SDK turns into one proposal.
 *
 * An address is written into the request as it is, and a swap's deposit address comes from a
 * server. One that carries a character of the request's own syntax could add a payment the
 * screen never showed, so anything but the letters and digits every Zcash address is made of
 * is refused.
 *
 * @throws ZcashAdapter.ZcashError.InvalidAddress for such an address.
 */
internal fun zcashPaymentUri(outputs: List<ZcashAdapter.TransferOutput>): String {
    outputs.forEach { if (!isAddressText(it.address)) throw ZcashAdapter.ZcashError.InvalidAddress }

    val queryParams = mutableListOf<String>()

    outputs.forEachIndexed { index, output ->
        if (index == 0) {
            queryParams.add("address=${output.address}")
            queryParams.add("amount=${output.amount.toPlainString()}")
            if (output.memo.isNotEmpty()) {
                queryParams.add("memo=${encodeBase64Url(output.memo)}")
            }
        } else {
            queryParams.add("address.$index=${output.address}")
            queryParams.add("amount.$index=${output.amount.toPlainString()}")
            if (output.memo.isNotEmpty()) {
                queryParams.add("memo.$index=${encodeBase64Url(output.memo)}")
            }
        }
    }

    return "zcash:?${queryParams.joinToString("&")}"
}

// Base58 and Bech32 addresses are ASCII letters and digits, nothing else
private fun isAddressText(address: String): Boolean =
    address.isNotEmpty() && address.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' }

private fun encodeBase64Url(string: String): String {
    val encoded = Base64.getEncoder().encodeToString(string.toByteArray(Charsets.UTF_8))
    return encoded
        .replace("+", "-")
        .replace("/", "_")
        .replace("=", "")
}
