package archx.master.app

import dev.archx.schema.Showfile
import java.io.IOException
import java.nio.file.Path
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/** Wo die Show liegt. Alle Aufrufe dürfen dauern und werfen [IOException], wenn sie nicht gelingen. */
interface ShowStore {
    fun load(): Showfile
    fun save(show: Showfile)

    /** Schreibt eine Sicherung neben der eigentlichen Datei, siehe ADR 0007. */
    fun backUp(show: Showfile)
}

/**
 * Lädt und speichert über den Savefile-Interpreter. Der Master selbst fasst keine Datei an (ADR 0007, ADR 0008):
 * er tauscht mit dem Programm nur die rohen Protobuf-Bytes über Standardein- und -ausgabe aus.
 *
 * @param command Aufruf des Interpreters, zum Beispiel `listOf("archx-interpreter")`.
 * @param autosaveDir Ordner für Sicherungen; null = keine Sicherungen.
 */
class InterpreterShowStore(
    private val command: List<String>,
    private val file: Path,
    private val autosaveDir: Path?,
    private val backupsToKeep: Int = 10,
    private val timeoutMs: Long = 10_000,
) : ShowStore {

    override fun load(): Showfile =
        Showfile.parseFrom(run(listOfNotNull("load", file.toString(), autosaveDir?.toString()), ByteArray(0)))

    override fun save(show: Showfile) {
        run(listOf("save", file.toString()), show.toByteArray())
    }

    override fun backUp(show: Showfile) {
        val dir = autosaveDir ?: return
        run(listOf("autosave", file.toString(), dir.toString(), backupsToKeep.toString()), show.toByteArray())
    }

    private fun run(args: List<String>, input: ByteArray): ByteArray {
        val process = ProcessBuilder(command + args).start()
        try {
            // Alle drei Leitungen gleichzeitig bedienen: sonst warten beide Seiten auf einen vollen Puffer.
            val output = CompletableFuture.supplyAsync { process.inputStream.readBytes() }
            val errors = CompletableFuture.supplyAsync { process.errorStream.readBytes().decodeToString().trim() }
            val written = CompletableFuture.runAsync { process.outputStream.use { it.write(input) } }

            if (!process.waitFor(timeoutMs, TimeUnit.MILLISECONDS)) throw IOException("${command.first()} antwortet nicht")
            val remarks = errors.get(timeoutMs, TimeUnit.MILLISECONDS)
            if (process.exitValue() != 0) throw IOException(remarks.ifEmpty { "${command.first()}: Fehler ${process.exitValue()}" })
            written.get(timeoutMs, TimeUnit.MILLISECONDS)
            if (remarks.isNotEmpty()) System.err.println(remarks)
            return output.get(timeoutMs, TimeUnit.MILLISECONDS)
        } catch (e: ExecutionException) {
            throw IOException("Verbindung zu ${command.first()} abgebrochen", e)
        } catch (e: TimeoutException) {
            throw IOException("${command.first()} antwortet nicht", e)
        } finally {
            process.destroyForcibly()
        }
    }
}
