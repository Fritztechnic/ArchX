package archx.master.app

import dev.archx.schema.Showfile
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.DisabledOnOs
import org.junit.jupiter.api.condition.OS
import org.junit.jupiter.api.io.TempDir
import patchbuilding.ExampleShow
import java.io.IOException
import java.nio.file.Path
import kotlin.io.path.readBytes
import kotlin.io.path.readText
import kotlin.io.path.writeBytes
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** Ein Shell-Skript spielt den Interpreter; das echte Programm testet sich in interpreter/ selbst. */
@DisabledOnOs(OS.WINDOWS)
class InterpreterShowStoreTest {
    @TempDir
    lateinit var dir: Path

    private val show = ExampleShow().exampleShow()

    /** Im Skript sind $1.. die Argumente, die der Master übergibt. */
    private fun store(script: String, autosave: Path? = null, timeoutMs: Long = 10_000) =
        InterpreterShowStore(listOf("sh", "-c", script, "interpreter"), dir.resolve("show.archx"), autosave, timeoutMs = timeoutMs)

    @Test
    fun loadReadsTheShowFromStandardOutput() {
        val raw = dir.resolve("raw.bin").apply { writeBytes(show.toByteArray()) }
        assertEquals(show, store("cat '$raw'").load())
    }

    @Test
    fun saveAndBackUpPassTheShowAndTheirArguments() {
        val s = store("cat > '$dir/received'; echo \"$@\" > '$dir/args'", autosave = dir.resolve("backups"))
        s.save(show)
        assertEquals(show, Showfile.parseFrom(dir.resolve("received").readBytes()))
        assertEquals("save $dir/show.archx", dir.resolve("args").readText().trim())
        s.backUp(show)
        assertEquals("autosave $dir/show.archx $dir/backups 10", dir.resolve("args").readText().trim())
    }

    @Test
    fun withoutAFolderNothingIsBackedUp() = store("exit 1").backUp(show)

    @Test
    fun theErrorTextOfTheInterpreterIsPassedOn() {
        val error = assertFailsWith<IOException> { store("echo 'the file is incomplete' >&2; exit 1").load() }
        assertContains(error.message.orEmpty(), "the file is incomplete")
    }

    @Test
    fun aMissingProgramIsAnIoException() {
        val store = InterpreterShowStore(listOf("$dir/gibt-es-nicht"), dir.resolve("show.archx"), null)
        assertFailsWith<IOException> { store.load() }
    }

    @Test
    fun aHangingInterpreterIsStopped() {
        val start = System.nanoTime()
        assertFailsWith<IOException> { store("exec sleep 30", timeoutMs = 300).load() }
        assertTrue((System.nanoTime() - start) / 1_000_000 < 5_000)
    }

    @Test
    fun aFolderPassesNamesAndNeverOverwritesOnCreate() {
        val script = "echo \"$@\" >> '$dir/args'; case \"$1\" in list) printf 'b\\nEine Show\\n';; create) cat > '$dir/received';; esac"
        val folder = InterpreterShowFolder(listOf("sh", "-c", script, "interpreter"), dir, null)
        assertEquals(listOf("b", "Eine Show"), folder.names())
        folder.create("Neu", show)
        assertEquals(show, Showfile.parseFrom(dir.resolve("received").readBytes()))
        assertEquals(listOf("list $dir", "create $dir/Neu.archx"), dir.resolve("args").readText().trim().lines())
    }
}
