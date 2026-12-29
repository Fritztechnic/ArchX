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
    /** Die .archx-Datei der Show; null = eingebaute Beispielshow, die nicht gespeichert wird. */
    val showFile: String? = null,
    /** Ordner, aus dem die GUI Shows öffnet und in dem sie neue anlegt; null = der Ordner von [showFile]. */
    val showDir: String? = null,
    /** Ordner für automatische Sicherungen; null = keine. */
    val autosaveDir: String? = null,
    /** Programm, das .archx-Dateien liest und schreibt. */
    val interpreter: String = "archx-interpreter",
    /** Ordner mit Geräten der Open Fixture Library; null = nur die Typen der Show und die eingebauten. */
    val fixtureDir: String? = null,
    /** Programm, das [fixtureDir] liest. */
    val fixtureReader: String = "ofl_library",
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
              --gui-port N      TCP-Port für die GUI, 0..65535        (Vorgabe ${GuiLinkServer.DEFAULT_GUI_PORT}, nur 127.0.0.1)
              --dmx-host H      Rechner des DMX-Submasters            (Vorgabe 127.0.0.1)
              --dmx-port N      TCP-Port des DMX-Submasters, 1..65535 (Vorgabe $DEFAULT_DMX_PORT)
              --show DATEI      Show laden und dorthin speichern      (Vorgabe: eingebaute Beispielshow)
              --show-dir O      Ordner der Shows, die die GUI öffnen kann (Vorgabe: der von --show)
                                Ohne --show beginnt der Master mit der zuletzt gespeicherten daraus.
              --autosave-dir O  Ordner für Sicherungen, nur mit --show oder --show-dir (Vorgabe: keine)
              --interpreter P   Programm für .archx-Dateien           (Vorgabe archx-interpreter im Suchpfad)
              --fixture-dir O   Ordner mit Geräten der Open Fixture Library (Vorgabe: keine)
              --fixture-reader P Programm, das sie liest              (Vorgabe ofl_library im Suchpfad)
              --help, -h        diese Hilfe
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
                    "--show", "--show-dir", "--autosave-dir", "--interpreter", "--fixture-dir", "--fixture-reader" -> {
                        val value = args.getOrNull(i + 1) ?: return Args.Invalid("$option: Wert fehlt")
                        if (value.isBlank()) return Args.Invalid("$option: darf nicht leer sein")
                        config = when (option) {
                            "--show" -> config.copy(showFile = value)
                            "--show-dir" -> config.copy(showDir = value)
                            "--autosave-dir" -> config.copy(autosaveDir = value)
                            "--fixture-dir" -> config.copy(fixtureDir = value)
                            "--fixture-reader" -> config.copy(fixtureReader = value)
                            else -> config.copy(interpreter = value)
                        }
                        i += 2
                    }
                    else -> return Args.Invalid("Unbekanntes Argument: $option")
                }
            }
            if (config.autosaveDir != null && config.showFile == null && config.showDir == null) {
                return Args.Invalid("--autosave-dir: nur zusammen mit --show oder --show-dir")
            }
            return Args.Run(config)
        }
    }
}
