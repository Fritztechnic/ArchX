package archx.master.app

import archx.master.guilink.GuiLinkServer

/** Einstellungen des Masters aus der Kommandozeile. */
data class MasterConfig(
    /** TCP-Port, auf dem der Master die GUI erwartet (nur 127.0.0.1). 0 = das System wählt (Tests). */
    val guiPort: Int = GuiLinkServer.DEFAULT_GUI_PORT,
    /** Rechner des DMX-Submasters (Phase 2: direkte Leitung; Phase 3: Divider/Assembler). */
    val dmxHost: String = "127.0.0.1",
    /** TCP-Port des DMX-Submasters. */
    val dmxPort: Int = DEFAULT_DMX_PORT,
) {
    /** Ergebnis von [parse]. */
    sealed interface Args {
        data class Run(val config: MasterConfig) : Args
        data object Help : Args
        data class Invalid(val message: String) : Args
    }

    companion object {
        const val DEFAULT_DMX_PORT = 46101

        /** Hilfe (fertig): Text für --help und für Fehlermeldungen. */
        fun usage(): String = """
            Aufruf: master [Optionen]
              --gui-port N    TCP-Port für die GUI, 0..65535        (Vorgabe ${GuiLinkServer.DEFAULT_GUI_PORT}, nur 127.0.0.1)
              --dmx-host H    Rechner des DMX-Submasters            (Vorgabe 127.0.0.1)
              --dmx-port N    TCP-Port des DMX-Submasters, 1..65535 (Vorgabe $DEFAULT_DMX_PORT)
              --help, -h      diese Hilfe
        """.trimIndent()

        /**
         * Setzt die Kommandozeile in eine [MasterConfig] um. Ungültiges ergibt [Args.Invalid] mit einer Meldung,
         * die die Option nennt; geworfen wird nie. Steht eine Option mehrfach da, gilt die letzte.
         */
        fun parse(args: Array<String>): Args {
            var config = MasterConfig()
            var i = 0

            while (i < args.size){
                when(val option = args[i]){
                    "--help", "-h" -> return Args.Help

                    "--gui-port" -> {
                        if (i + 1 >= args.size){
                            return Args.Invalid("--gui-port: Wert fehlt")
                        }
                        val value = args[i + 1].toIntOrNull()
                        if (value == null || value !in  0..65535){
                            return Args.Invalid("--gui-port: ungültiger Port \'${args[i + 1]}\', erlaubt 0..65535")
                        }
                        config = config.copy(guiPort = value)
                        i += 2
                    }

                    "--dmx-port" -> {
                        if (i + 1 >= args.size){
                            return Args.Invalid("--dmx-port: Wert fehlt")
                        }
                        val value = args[i + 1].toIntOrNull()
                        if (value == null || value !in  1..65535){
                            return Args.Invalid("--dmx-port: ungültiger Port \'${args[i + 1]}\', erlaubt 1..65535")
                        }
                        config = config.copy(dmxPort = value)
                        i += 2
                    }

                    "--dmx-host" -> {
                        if (i + 1 >= args.size){
                            return Args.Invalid("--dmx-host: Wert fehlt")
                        }
                        val host = args[i + 1]
                        if (host.isBlank()){
                            return Args.Invalid("--dmx-host: darf nicht leer sein")
                        }
                        config = config.copy(dmxHost = host)
                        i += 2
                    }
                    else -> return Args.Invalid("Unbekanntes Argument: $option")
                }
            }
            return Args.Run(config)
        }
    }
}
