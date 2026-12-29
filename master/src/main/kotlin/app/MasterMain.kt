package archx.master.app

import patchbuilding.ExampleShow
import kotlin.system.exitProcess

/**
 * Programm "master" (Phase 2): startet den Master mit der eingebauten Beispielshow.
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

    val show = ExampleShow().exampleShow()
    val app = MasterApp(config, show)

    try {
        app.start()
    }catch(e: Exception) {
        System.err.println("Start fehlgeschlagen: ${e.message ?: e}")
        exitProcess(1)
    }

  Runtime.getRuntime().addShutdownHook(Thread {app.close()})

    println("master läuft: GUI 127.0.0.1:${app.guiPort}, DMX ${config.dmxHost}:${config.dmxPort}")
    Thread.currentThread().join()


}
