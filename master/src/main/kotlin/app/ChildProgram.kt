package archx.master.app

import java.io.IOException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/** Was ein Programm ausgegeben hat. [remarks] ist seine Fehlerausgabe, bei Erfolg also nur Hinweise. */
class ProgramResult(val output: ByteArray, val remarks: String)

/**
 * Startet ein Hilfsprogramm, gibt ihm [input] und wartet auf das Ende.
 * @throws IOException wenn es nicht startet, einen Fehler meldet (dann mit dessen Text) oder zu lange braucht.
 */
fun runProgram(command: List<String>, input: ByteArray = ByteArray(0), timeoutMs: Long = 10_000): ProgramResult {
    val process = ProcessBuilder(command).start()
    try {
        // Alle drei Leitungen gleichzeitig bedienen: sonst warten beide Seiten auf einen vollen Puffer.
        val output = CompletableFuture.supplyAsync { process.inputStream.readBytes() }
        val errors = CompletableFuture.supplyAsync { process.errorStream.readBytes().decodeToString().trim() }
        val written = CompletableFuture.runAsync { process.outputStream.use { it.write(input) } }

        if (!process.waitFor(timeoutMs, TimeUnit.MILLISECONDS)) throw IOException("${command.first()} antwortet nicht")
        val remarks = errors.get(timeoutMs, TimeUnit.MILLISECONDS)
        if (process.exitValue() != 0) throw IOException(remarks.ifEmpty { "${command.first()}: Fehler ${process.exitValue()}" })
        // Wer keine Eingabe erwartet, darf enden, ohne sie zu lesen.
        if (input.isNotEmpty()) written.get(timeoutMs, TimeUnit.MILLISECONDS)
        return ProgramResult(output.get(timeoutMs, TimeUnit.MILLISECONDS), remarks)
    } catch (e: ExecutionException) {
        throw IOException("Verbindung zu ${command.first()} abgebrochen", e)
    } catch (e: TimeoutException) {
        throw IOException("${command.first()} antwortet nicht", e)
    } finally {
        process.destroyForcibly()
    }
}
