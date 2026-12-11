package io.horizontalsystems.walletkit.modules.enteraddress

import io.horizontalsystems.walletkit.entities.Account
import io.horizontalsystems.walletkit.entities.AccountOrigin
import io.horizontalsystems.walletkit.entities.AccountType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.math.BigInteger

class OtherWalletAddressesTest {

    private fun account(id: String) = Account(
        id = id,
        name = "Wallet $id",
        type = AccountType.EvmAddress("0x$id"),
        origin = AccountOrigin.Restored,
        level = 0,
    )

    private val accounts = listOf(account("1"), account("2"), account("3"))

    @Test
    fun activeAccountIsLeftOut() = runBlocking {
        val wallets = otherWalletAddresses(accounts, activeAccountId = "2") { "address-${it.id}" }

        assertEquals(
            listOf(SContact("Wallet 1", "address-1"), SContact("Wallet 3", "address-3")),
            wallets
        )
    }

    @Test
    fun walletsWithKeysComeFirstEachGroupByName() = runBlocking {
        fun named(name: String, type: AccountType) =
            Account(id = name, name = name, type = type, origin = AccountOrigin.Restored, level = 0)

        val unordered = listOf(
            named("watch B", AccountType.EvmAddress("0x1")),
            named("Zebra", AccountType.EvmPrivateKey(BigInteger.ONE)),
            named("Watch a", AccountType.EvmAddress("0x2")),
            named("apple", AccountType.EvmPrivateKey(BigInteger.TWO)),
        )

        assertEquals(
            listOf("apple", "Zebra", "Watch a", "watch B"),
            otherWalletAddresses(unordered, activeAccountId = null) { "address" }.map { it.name }
        )
    }

    @Test
    fun accountWithoutAnAddressIsLeftOut() = runBlocking {
        val wallets = otherWalletAddresses(accounts, activeAccountId = null) {
            when (it.id) {
                "1" -> null
                "2" -> error("unsupported account type")
                else -> "address-${it.id}"
            }
        }

        assertEquals(listOf(SContact("Wallet 3", "address-3")), wallets)
    }

    @Test
    fun cancellationIsNotSwallowed() {
        assertThrows(CancellationException::class.java) {
            runBlocking {
                otherWalletAddresses(accounts, activeAccountId = null) { throw CancellationException() }
            }
        }
    }
}
