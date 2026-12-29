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

/** Ein Ordner voller Shows. Namen sind ohne Pfad und Endung. Aufrufe dürfen dauern und werfen [IOException]. */
interface ShowFolder {
    /** Die zuletzt gespeicherte zuerst. */
    fun names(): List<String>

    /** Zugriff auf eine Show aus [names]. Fremde Namen vorher prüfen, siehe [showNameError]. */
    fun open(name: String): ShowStore

    /** Legt die Datei an. Gibt es sie schon, bleibt sie, wie sie ist, und es wirft. */
    fun create(name: String, show: Showfile): ShowStore
}

/** Alle .archx-Dateien in [dir], gelesen und angelegt vom Interpreter. */
class InterpreterShowFolder(
    private val command: List<String>,
    private val dir: Path,
    private val autosaveDir: Path?,
    private val timeoutMs: Long = 10_000,
) : ShowFolder {
    override fun names(): List<String> =
        interpret(command, listOf("list", dir.toString()), ByteArray(0), timeoutMs).decodeToString().lines().filter { it.isNotEmpty() }

    override fun open(name: String): ShowStore = InterpreterShowStore(command, file(name), autosaveDir, timeoutMs = timeoutMs)

    override fun create(name: String, show: Showfile): ShowStore {
        interpret(command, listOf("create", file(name).toString()), show.toByteArray(), timeoutMs)
        return open(name)
    }

    private fun file(name: String): Path = dir.resolve(name + SHOW_EXTENSION)
}

const val SHOW_EXTENSION = ".archx"

/** Warum eine neue Show nicht [name] heißen darf, sonst null. Der Name wird zum Dateinamen, auch auf anderen Systemen. */
fun showNameError(name: String): String? = when {
    name.isBlank() -> "Der Name fehlt"
    name.length > 40 -> "Der Name darf höchstens 40 Zeichen haben"
    name.any { !it.isLetterOrDigit() && it !in " -_.()" } -> "Im Namen gehen nur Buchstaben, Ziffern, Leerzeichen und - _ . ( )"
    name != name.trim() || name.startsWith(".") || name.endsWith(".") -> "Am Rand des Namens gehen kein Leerzeichen und kein Punkt"
    else -> null
}

private fun interpret(command: List<String>, args: List<String>, input: ByteArray, timeoutMs: Long): ByteArray {
    val result = runProgram(command + args, input, timeoutMs)
    if (result.remarks.isNotEmpty()) System.err.println(result.remarks)
    return result.output
}
