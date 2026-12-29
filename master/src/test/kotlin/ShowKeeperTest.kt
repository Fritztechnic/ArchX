package archx.master.app

import dev.archx.schema.Showfile
import dev.archx.schema.showfile
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ShowKeeperTest {
    private class FakeStore : ShowStore {
        val saved = CopyOnWriteArrayList<String>()
        val backups = CopyOnWriteArrayList<String>()
        @Volatile var broken = false
        override fun load(): Showfile = Showfile.getDefaultInstance()
        override fun save(show: Showfile) { check(); saved += show.name }
        override fun backUp(show: Showfile) { check(); backups += show.name }
        private fun check() { if (broken) throw IOException("Platte voll") }
    }

    private val store = FakeStore()
    private val results = CopyOnWriteArrayList<String?>()
    @Volatile private var revision = 0L

    private val keeper = ShowKeeper(
        store, show = { showfile { name = "Stand $revision" } }, revision = { revision }, onSaved = { results += it }, backupIntervalMs = 20,
    )

    @AfterEach
    fun cleanup() = keeper.close()

    private fun awaitTrue(cond: () -> Boolean): Boolean {
        val end = System.nanoTime() + 3_000_000_000
        while (System.nanoTime() < end) if (cond()) return true else Thread.sleep(5)
        return cond()
    }

    @Test
    fun onlyChangesAreBackedUpAndEachOnce() {
        Thread.sleep(100)
        assertEquals(emptyList<String>(), store.backups)
        revision = 1
        assertTrue(awaitTrue { store.backups.isNotEmpty() })
        Thread.sleep(100)
        assertEquals(listOf("Stand 1"), store.backups)
    }

    @Test
    fun aFailedBackupIsTriedAgain() {
        store.broken = true
        revision = 1
        Thread.sleep(100)
        store.broken = false
        assertTrue(awaitTrue { store.backups.toList() == listOf("Stand 1") })
    }

    @Test
    fun savingReportsSuccessAndFailure() {
        assertTrue(keeper.requestSave())
        assertTrue(awaitTrue { results.size == 1 })
        store.broken = true
        keeper.requestSave()
        assertTrue(awaitTrue { results.size == 2 })
        assertEquals(listOf(null, "Platte voll"), results.toList())
        assertEquals(listOf("Stand 0"), store.saved)
    }

    @Test
    fun closingSecuresTheLastChange() {
        val slow = ShowKeeper(store, { showfile { name = "Ende" } }, { revision }, {}, backupIntervalMs = 60_000)
        revision = 5
        slow.close()
        assertTrue("Ende" in store.backups)
        assertFalse(slow.requestSave())
    }
}
