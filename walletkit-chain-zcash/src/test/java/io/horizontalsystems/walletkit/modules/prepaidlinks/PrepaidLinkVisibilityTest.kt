package io.horizontalsystems.walletkit.modules.prepaidlinks

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PrepaidLinkVisibilityTest {

    private fun record(id: String, accountId: String?) = PrepaidLinkRecord(
        id = id,
        link = "",
        address = "",
        amount = "0.001",
        description = null,
        createdAt = 0,
        state = PrepaidLinkState.Funded,
        accountId = accountId,
    )

    @Test
    fun aDuressPin_showsOnlyTheLinksOfItsAccounts() {
        val links = listOf(record("main", "a1"), record("duress", "a2"))
        assertEquals(listOf("duress"), links.filter { PrepaidLinkVisibility(setOf("a2"), mainPin = false).shows(it.accountId) }.map { it.id })
    }

    @Test
    fun aLinkSavedWithoutItsAccount_showsOnlyUnderTheMainPin() {
        assertTrue(PrepaidLinkVisibility(setOf("a1"), mainPin = true).shows(null))
        assertFalse(PrepaidLinkVisibility(setOf("a2"), mainPin = false).shows(null))
    }
}
