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
 * @param saved der Stand, der schon in der Datei steht.
 * @param onSaved Ergebnis jedes gewünschten Speicherns, null = gelungen, sonst die Fehlermeldung.
 */
class ShowKeeper(
    private val store: ShowStore,
    private val show: () -> Showfile,
    private val revision: () -> Long,
    private val onSaved: (error: String?) -> Unit,
    backupIntervalMs: Long = 5_000,
    saved: Long = revision(),
) : AutoCloseable {
    private val thread = Executors.newSingleThreadScheduledExecutor { task ->
        Thread(task, "master_show_keeper").apply { isDaemon = true }
    }
    @Volatile private var saved = saved   // Bis hierher steht alles in der Showdatei.
    private var secured = saved           // Bis hierher steht alles in irgendeiner Datei, auch Sicherungen zählen. Nur im Thread benutzen.
    private var lastProblem: String? = null

    init {
        thread.scheduleWithFixedDelay(::backUp, backupIntervalMs, backupIntervalMs, TimeUnit.MILLISECONDS)
    }

    /** Gibt es Änderungen, die nicht in der Showdatei stehen? */
    val unsaved: Boolean get() = revision() != saved

    /** Kehrt sofort zurück; false nach [close]. */
    fun requestSave(): Boolean = try {
        thread.execute { val error = save(); runCatching { onSaved(error) } }
        true
    } catch (_: RejectedExecutionException) {
        false
    }

    /** Speichert und wartet darauf. Null, wenn es gelungen ist, sonst die Fehlermeldung. [onSaved] läuft nicht. */
    fun saveNow(): String? = try {
        thread.submit(::save).get()
    } catch (_: RejectedExecutionException) {
        "Die Show ist schon geschlossen"
    }

    private fun save(): String? {
        // Zuerst die Nummer: kommt danach noch eine Änderung, wird sie eben noch einmal gesichert.
        val current = revision()
        val error = runCatching { store.save(show()) }.exceptionOrNull() ?: run {
            saved = current
            secured = current
            return null
        }
        return error.message ?: error.toString()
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
