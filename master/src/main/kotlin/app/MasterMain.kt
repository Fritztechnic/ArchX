package archx.master.app

import patchbuilding.ExampleShow
import java.nio.file.Path
import kotlin.system.exitProcess

/**
 * Programm "master": startet den Master mit der Show aus --show oder mit der eingebauten Beispielshow.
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

    val store = config.showFile?.let { file ->
        InterpreterShowStore(listOf(config.interpreter), Path.of(file), config.autosaveDir?.let(Path::of))
    }

    val app = try {
        val show = store?.load() ?: ExampleShow().exampleShow()
        MasterApp(config, show, store).apply { start() }
    }catch(e: Exception) {
        System.err.println("Start fehlgeschlagen: ${e.message ?: e}")
        exitProcess(1)
    }

    Runtime.getRuntime().addShutdownHook(Thread { app.close() })

    println("master läuft: GUI 127.0.0.1:${app.guiPort}, DMX ${config.dmxHost}:${config.dmxPort}")
    Thread.currentThread().join()
}
