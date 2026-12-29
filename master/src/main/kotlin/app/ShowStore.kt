package archx.master.app

import dev.archx.schema.Showfile
import java.io.IOException
import java.nio.file.Path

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

    private fun run(args: List<String>, input: ByteArray): ByteArray = interpret(command, args, input, timeoutMs)
}

private fun interpret(command: List<String>, args: List<String>, input: ByteArray, timeoutMs: Long): ByteArray {
    val result = runProgram(command + args, input, timeoutMs)
    if (result.remarks.isNotEmpty()) System.err.println(result.remarks)
    return result.output
}
