package archx.master.app

import dev.archx.schema.Showfile
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit

/**
 * Speichert die laufende Show auf Wunsch und sichert sie regelmäßig, wenn sie sich geändert hat (ADR 0007).
 * Alles läuft in einem eigenen Thread: eine langsame Platte darf weder Übergänge noch die GUI aufhalten.
 *
 * @param revision ändert sich mit jeder Änderung an der Show.
 * @param onSaved Ergebnis jedes gewünschten Speicherns, null = gelungen, sonst die Fehlermeldung.
 */
class ShowKeeper(
    private val store: ShowStore,
    private val show: () -> Showfile,
    private val revision: () -> Long,
    private val onSaved: (error: String?) -> Unit,
    backupIntervalMs: Long = 5_000,
) : AutoCloseable {
    private val thread = Executors.newSingleThreadScheduledExecutor { task ->
        Thread(task, "master_show_keeper").apply { isDaemon = true }
    }
    private var secured = revision()      // Bis hierher steht alles in einer Datei. Nur im Thread benutzen.
    private var lastProblem: String? = null

    init {
        thread.scheduleWithFixedDelay(::backUp, backupIntervalMs, backupIntervalMs, TimeUnit.MILLISECONDS)
    }

    /** Kehrt sofort zurück; false nach [close]. */
    fun requestSave(): Boolean = try {
        thread.execute(::save)
        true
    } catch (_: RejectedExecutionException) {
        false
    }

    private fun save() {
        // Zuerst die Nummer: kommt danach noch eine Änderung, wird sie eben noch einmal gesichert.
        val saved = revision()
        val error = runCatching { store.save(show()) }.exceptionOrNull()
        if (error == null) secured = saved
        runCatching { onSaved(error?.let { it.message ?: it.toString() }) }
    }

    private fun backUp() {
        val current = revision()
        if (current == secured) return
        val problem = runCatching { store.backUp(show()) }.exceptionOrNull()?.let { it.message ?: it.toString() }
        if (problem == null) secured = current
        // Ein dauerhafter Fehler steht einmal in der Ausgabe, nicht alle paar Sekunden.
        else if (problem != lastProblem) System.err.println("Sicherung fehlgeschlagen: $problem")
        lastProblem = problem
    }

    /** Sichert noch, was offen ist, und wartet darauf nur begrenzt. */
    override fun close() {
        try {
            thread.execute(::backUp)
        } catch (_: RejectedExecutionException) {
            return
        }
        thread.shutdown()
        try {
            if (!thread.awaitTermination(3, TimeUnit.SECONDS)) thread.shutdownNow()
        } catch (_: InterruptedException) {
            thread.shutdownNow()
            Thread.currentThread().interrupt()
        }
    }
}
