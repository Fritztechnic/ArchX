package archx.master.app

import dev.archx.schema.Showfile
import patchbuilding.ExampleShow
import patchbuilding.validateShow
import java.nio.file.Path
import kotlin.system.exitProcess

/**
 * Programm "master": startet den Master mit der Show aus --show, mit der letzten aus --show-dir oder mit der eingebauten Beispielshow.
 *
 * Alle Threads darunter sind Daemon-Threads, deshalb wartet der Haupt-Thread bis Strg+C.
 */
fun main(args: Array<String>) {
   val config = when(val args = MasterConfig.parse(args)) {
        MasterConfig.Args.Help -> {
            println(MasterConfig.usage())
            return
        }

        is MasterConfig.Args.Invalid -> {
            System.err.println("${args.message}\n${MasterConfig.usage()}")
            exitProcess(2)
        }

        is MasterConfig.Args.Run -> args.config
    }

    val app = try {
        val first = firstShow(config)
        MasterApp(config, first.show, first.store, first.name, showFolder(config), config.fixtureDir?.let { dir -> { readFixtures(config.fixtureReader, dir) } }).apply { start() }
    }catch(e: Exception) {
        System.err.println("Start fehlgeschlagen: ${e.message ?: e}")
        exitProcess(1)
    }

    Runtime.getRuntime().addShutdownHook(Thread { app.close() })

    println("master läuft: GUI 127.0.0.1:${app.guiPort}, DMX ${config.dmxHost}:${config.dmxPort}")
    Thread.currentThread().join()
}

/** [name] ist der im Ordner der Shows, leer = sie liegt nicht dort. */
internal class FirstShow(val show: Showfile, val store: ShowStore?, val name: String)

internal fun showFolder(config: MasterConfig): ShowFolder? {
    val dir = config.showDir?.let(Path::of) ?: config.showFile?.let { Path.of(it).toAbsolutePath().parent } ?: return null
    return InterpreterShowFolder(listOf(config.interpreter), dir, config.autosaveDir?.let(Path::of))
}

/** Eine ausdrücklich verlangte Show muss sich laden lassen. Klappt es mit der letzten nicht, geht es ohne sie los. */
internal fun firstShow(config: MasterConfig): FirstShow {
    config.showFile?.let { file ->
        val path = Path.of(file).toAbsolutePath().normalize()
        val dir = config.showDir?.let { Path.of(it).toAbsolutePath().normalize() } ?: path.parent
        val name = path.fileName.toString().takeIf { path.parent == dir && it.endsWith(SHOW_EXTENSION) }?.removeSuffix(SHOW_EXTENSION)
        val store = InterpreterShowStore(listOf(config.interpreter), Path.of(file), config.autosaveDir?.let(Path::of))
        return FirstShow(store.load(), store, name.orEmpty())
    }
    try {
        val folder = showFolder(config)
        folder?.names()?.firstOrNull()?.let { name ->
            val store = folder.open(name)
            return FirstShow(store.load().also(::validateShow), store, name)
        }
    } catch (e: Exception) {
        System.err.println("Die letzte Show lässt sich nicht öffnen, es geht mit der Beispielshow los: ${e.message ?: e}")
    }
    return FirstShow(ExampleShow().exampleShow(), null, "")
}
