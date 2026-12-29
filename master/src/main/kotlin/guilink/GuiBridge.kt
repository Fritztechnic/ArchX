package archx.master.guilink

import archx.guilink.proto.GuiToMaster
import archx.guilink.proto.MasterToGui
import archx.master.dmxlink.OutputLink
import dev.archx.master.ValueEngine
import dev.archx.schema.Attribute


/** Quellen-Nummer der GUI in der [ValueEngine] (HTP/LTP unterscheidet Quellen). Später: Pult, Playbacks. */
const val GUI_SOURCE_ID = 1

/** Hilfe (fertig): Show-Universum (einsbasiert) -> Universum auf der Leitung (nullbasiert, wie Art-Net). */
fun linkUniverseOf(showUniverse: Int): Int = showUniverse - 1

class BridgeStats(
    var commandsApplied: Long = 0,
    var commandsRejected: Long = 0,
)

/**
 * Logik zwischen GUI-Protokoll und Master, ohne Sockets (dadurch ohne Netzwerk testbar).
 *
 * Regeln (GuiBridgeTest):
 *  - [onCommand] mit SetValue: Attributname -> Attribut ([AttributeNames]), dann
 *    `engine.setValue(GUI_SOURCE_ID, patchId, attribut, wert, zelle)` (Zelle 0 = ganzes Fixture). Danach genau EIN Rahmen für das Universum
 *    des Patches über [output] (`output.sendFrame(linkUniverseOf(universe), engine.frame(universe))`),
 *    nicht für andere Universen.
 *  - Ungültige Befehle werden gezählt (commandsRejected) und sonst ignoriert, ohne Ausnahme und ohne Ausgabe:
 *    unbekannter Patch, Patch ohne Ausgabe ([isOutputPatch] false oder Typ fehlt), unbekannter Attributname,
 *    unbekannte Zelle, Attribut ohne Kanal am Patch (engine wirft IllegalArgumentException), NaN/Unendlich, kein oneof gesetzt.
 *  - Werte werden auf 0..1 begrenzt; die GUI-Werte werden gemerkt (Quelle GUI), damit [initialView]
 *    sie nach jedem Verbinden wieder anzeigt (der Master ist die Wahrheit).
 *  - Andere Quellen in der Engine bleiben erhalten und werden mit HTP/LTP gemischt.
 *  - [publishAll] sendet für jedes Universum mit Ausgabe-Patches genau einen Rahmen, aufsteigend.
 *  - Thread-sicher: Der Zugriff auf Engine und gemerkte Werte läuft unter einem Lock
 *    (die Engine selbst ist nicht thread-sicher). Auch gesendet wird darunter, damit die Rahmen in der
 *    Reihenfolge der Befehle ankommen; [output] darf deshalb nicht blockieren.
 */
class GuiBridge(
    private val engine: ValueEngine,
    private val output: OutputLink,
) : GuiLinkHandler {
    val stats = BridgeStats()
    private val guiValues = mutableMapOf<Target, Float>()
    private val lock = Any()

    /** Zelle 0 = die gemeinsamen Kanäle des Fixtures. */
    private data class Target(val patchId: Int, val cell: Int, val attribute: Attribute)

    /** Schickt nach dem Laden einer Show den Stand aller Universen einmal an die Ausgabe (Standardwerte!). */
    fun publishAll() {
        synchronized(lock){
            engine.show.patchList
                .filter { patch -> isOutputPatch(patch) }
                .map { patch -> patch.universe }
                .distinct()
                .sorted()
                .forEach { universe -> output.sendFrame(linkUniverseOf(universe), engine.frame(universe)) }
        }
    }

    override fun initialView(): MasterToGui {
        return synchronized(lock){
            buildShowView(engine.show){ patchId, attribute -> guiValues[Target(patchId, 0, attribute)] }
        }
    }

    override fun onCommand(command: GuiToMaster) {
        if (command.msgCase != GuiToMaster.MsgCase.SET_VALUE){
            synchronized(lock){
                stats.commandsRejected++
            }
            return
        }

        val cmd = command.setValue
        val rawValue = cmd.value

        if(!rawValue.isFinite()){
            synchronized(lock){stats.commandsRejected++}
            return
        }

        val attribute = AttributeNames.attributeFromName(cmd.attribute)
        if (attribute == null){
            synchronized(lock){
                stats.commandsRejected++
            }
            return
        }

        val clampedValue = rawValue.coerceIn(0f, 1f)

        synchronized(lock){
            val patch= engine.show.patchList.find { it.id == cmd.patchId }
            val hasValidType = patch != null  &&
                    engine.show.fixtureTypesList.any{it.id == patch.fixtureTypeId}

            if(patch == null || !isOutputPatch(patch) || !hasValidType){
                stats.commandsRejected++
                return
            }

            try {
                engine.setValue(GUI_SOURCE_ID, cmd.patchId, attribute, clampedValue, cmd.cell)
            }catch (e: IllegalArgumentException){
                stats.commandsRejected++
                return
            }

            guiValues[Target(cmd.patchId, cmd.cell, attribute)] = clampedValue
            stats.commandsApplied++

            // Unter dem Lock senden: sonst könnte ein älterer Rahmen einen neueren überholen.
            output.sendFrame(linkUniverseOf(patch.universe), engine.frame(patch.universe))
        }
    }
}
