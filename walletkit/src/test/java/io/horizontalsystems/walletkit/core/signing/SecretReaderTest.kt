package io.horizontalsystems.walletkit.core.signing

import io.horizontalsystems.walletkit.core.storage.AccountRecord
import io.horizontalsystems.walletkit.core.storage.AccountsStorage
import io.horizontalsystems.walletkit.core.storage.SecretList
import io.horizontalsystems.walletkit.core.storage.SecretString
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class SecretReaderTest {
    private val accountId = "account"
    private val secret = AccountSecret.from(SigningFixture.mnemonic)!!
    private val purpose = SecretPurpose.Export(SecretExportReason.Backup)
    private val otherPurpose = SecretPurpose.Export(SecretExportReason.RevealToUser)

    private fun reader(requiresUserInteraction: Boolean): Triple<SecretReader, InMemorySecretSource, PendingSecretRequestStore> {
        val source = InMemorySecretSource(secret, requiresUserInteraction)
        val store = PendingSecretRequestStore()
        return Triple(SecretReader(source, store), source, store)
    }

    private fun <T> SecretReader.read(
        initiation: SecretInitiation,
        purpose: SecretPurpose = this@SecretReaderTest.purpose,
        onServedLater: ((T) -> Unit)? = null,
        body: (AccountSecret) -> T,
    ): T = runBlocking { withSecret(accountId, purpose, initiation, onServedLater, body) }

    // The record is read and the secret is used on the reader's dispatcher, not on the caller's thread.
    @Test
    fun secretIsReadAndUsedOffTheCallersThread() {
        val (reader, source, store) = reader(requiresUserInteraction = true)
        val caller = Thread.currentThread()
        val threads = mutableListOf<Thread>()
        source.onRead = { threads.add(Thread.currentThread()) }
        store.park(PendingSecretRequest(purpose) { threads.add(Thread.currentThread()) }, accountId)

        reader.read(SecretInitiation.User, otherPurpose) { threads.add(Thread.currentThread()) }

        assertEquals(3, threads.size)
        assertTrue(threads.none { it === caller })
    }

    @Test
    fun backgroundReadOfASourceWithoutPromptIsServedAtOnce() {
        val (reader, source, store) = reader(requiresUserInteraction = false)

        assertEquals(1, reader.read(SecretInitiation.Background) { 1 })
        assertEquals(1, source.readCount)
        assertTrue(store.pending(accountId).isEmpty())
    }

    @Test
    fun backgroundReadOfAPromptingSourceIsParkedAndServedByTheNextUserRead() {
        val (reader, source, store) = reader(requiresUserInteraction = true)
        val servedLater = mutableListOf<Int>()

        assertThrows(AccountSignerError.InteractionRequired::class.java) {
            reader.read<Int>(SecretInitiation.Background, onServedLater = { servedLater.add(it) }) { 7 }
        }
        assertEquals(0, source.readCount)
        assertEquals(1, store.pending(accountId).size)

        assertEquals(2, reader.read(SecretInitiation.User, otherPurpose) { 2 })

        assertEquals(1, source.readCount)
        assertEquals(listOf(7), servedLater)
        assertTrue(store.pending(accountId).isEmpty())
    }

    @Test
    fun parkedRequestIsServedAlsoWhenTheUserReadFails() {
        val (reader, _, store) = reader(requiresUserInteraction = true)
        var served = false

        runCatching { reader.read(SecretInitiation.Background) { served = true } }
        assertThrows(IllegalStateException::class.java) {
            reader.read<Unit>(SecretInitiation.User, otherPurpose) { error("failed") }
        }

        assertTrue(served)
        assertTrue(store.pending(accountId).isEmpty())
    }

    @Test
    fun parkedRequestThatFailsWaitsForTheNextReadAndDoesNotFailTheUserRead() {
        val (reader, _, store) = reader(requiresUserInteraction = true)
        var attempts = 0

        runCatching {
            reader.read(SecretInitiation.Background) {
                attempts += 1
                check(attempts > 1) { "first attempt fails" }
            }
        }

        assertEquals(1, reader.read(SecretInitiation.User, otherPurpose) { 1 })
        assertEquals(1, store.pending(accountId).size)

        reader.read(SecretInitiation.User, otherPurpose) { 1 }
        assertEquals(2, attempts)
        assertTrue(store.pending(accountId).isEmpty())
    }

    @Test
    fun requestWithTheSamePurposeReplacesTheParkedOne() {
        val (reader, _, store) = reader(requiresUserInteraction = true)
        val served = mutableListOf<String>()

        runCatching { reader.read(SecretInitiation.Background) { served.add("first") } }
        runCatching { reader.read(SecretInitiation.Background) { served.add("second") } }
        runCatching { reader.read(SecretInitiation.Background, otherPurpose) { served.add("other") } }
        assertEquals(2, store.pending(accountId).size)

        reader.read(SecretInitiation.User) { }
        assertEquals(listOf("second", "other"), served)
    }

    @Test
    fun requestsOfARemovedAccountAreNotServed() {
        val (reader, _, store) = reader(requiresUserInteraction = true)
        var served = false

        runCatching { reader.read(SecretInitiation.Background) { served = true } }
        store.remove(accountId)
        reader.read(SecretInitiation.User, otherPurpose) { }

        assertEquals(false, served)
    }

    // A request that fails after its account was removed has nothing to wait for.
    @Test
    fun failedRequestOfARemovedAccountIsNotRestored() {
        val (reader, _, store) = reader(requiresUserInteraction = true)

        for (removal in listOf({ store.remove(accountId) }, { store.clear() })) {
            store.park(PendingSecretRequest(purpose) { removal(); error("failed") }, accountId)

            reader.read(SecretInitiation.User, otherPurpose) { }
            assertTrue(store.pending(accountId).isEmpty())
        }
    }

    // The newer request was served by another drain while the older one was still being served.
    @Test
    fun obsoleteRequestIsNotRestored() {
        val store = PendingSecretRequestStore()
        val request = PendingSecretRequest(purpose) { }

        store.park(request, accountId)
        val older = store.drain(accountId)
        store.park(request, accountId)
        val newer = store.drain(accountId)
        assertEquals(1, newer.requests.size)

        store.finish(newer, emptyList())
        store.finish(older, older.requests)
        assertTrue(store.pending(accountId).isEmpty())
    }

    @Test
    fun removalOfTheAccountStopsTheServing() {
        val (reader, _, store) = reader(requiresUserInteraction = true)
        val served = mutableListOf<String>()

        store.park(PendingSecretRequest(purpose) { served.add("first"); store.remove(accountId) }, accountId)
        store.park(PendingSecretRequest(otherPurpose) { served.add("second") }, accountId)

        reader.read(SecretInitiation.User, otherPurpose) { }
        assertEquals(listOf("first"), served)
        assertTrue(store.pending(accountId).isEmpty())
    }

    // The call is cancelled while the source prompts the user.
    @Test
    fun readCancelledDuringThePromptUsesNoSecret() = runBlocking {
        val (reader, source, store) = reader(requiresUserInteraction = true)
        var useCount = 0
        store.park(PendingSecretRequest(purpose) { useCount += 1 }, accountId)

        // a job of its own, so that the test's is not cancelled
        val read = launch(Dispatchers.Default, CoroutineStart.LAZY) {
            reader.withSecret(accountId, otherPurpose, SecretInitiation.User) { useCount += 1 }
        }
        source.onRead = { read.cancel() }
        read.join()

        assertTrue(read.isCancelled)
        assertEquals(1, source.readCount)
        assertEquals(0, useCount)
        assertEquals(1, store.pending(accountId).size)
    }

    @Test
    fun keystoreSourceReadsTheRecordOfEachAccountType() = runBlocking {
        fun record(type: String, words: List<String>? = null, passphrase: String? = null, key: String? = null) =
            AccountRecord("id", "name", type, "Restored", false, false, words?.let { SecretList(it) }, passphrase?.let { SecretString(it) }, key?.let { SecretString(it) }, 0)

        val records = mapOf(
            "mnemonic" to record(AccountsStorage.MNEMONIC, SigningFixture.words, "pass"),
            "evm" to record(AccountsStorage.PRIVATE_KEY, key = "255"),
            "watch" to record("address", key = "0x00"),
            // what a column the Keystore key cannot decrypt looks like
            "locked" to record(AccountsStorage.MNEMONIC),
            "not a number" to record(AccountsStorage.PRIVATE_KEY, key = "abc"),
        )
        val source = KeystoreSecretSource { records[it] }
        suspend fun <T> read(id: String, body: (AccountSecret) -> T) = source.withSecret(id, purpose, SecretInitiation.User, body)

        val mnemonic = read("mnemonic") { it as AccountSecret.Mnemonic }
        assertEquals(SigningFixture.words, mnemonic.words)
        assertEquals("pass", mnemonic.passphrase)

        val evm = read("evm") { (it as AccountSecret.EvmPrivateKey).data }
        assertEquals(32, evm.size)
        assertEquals(255.toByte(), evm.last())

        for (id in listOf("watch", "locked", "not a number", "missing")) {
            assertThrows(AccountSignerError.SecretUnavailable::class.java) { runBlocking { read(id) { } } }
        }
    }
}
