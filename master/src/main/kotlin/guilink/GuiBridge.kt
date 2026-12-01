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
 *    `engine.setValue(GUI_SOURCE_ID, patchId, attribut, wert)`. Danach genau EIN Rahmen für das Universum
 *    des Patches über [output] (`output.sendFrame(linkUniverseOf(universe), engine.frame(universe))`),
 *    nicht für andere Universen.
 *  - Ungültige Befehle werden gezählt (commandsRejected) und sonst ignoriert, ohne Ausnahme und ohne Ausgabe:
 *    unbekannter Patch, Patch ohne Ausgabe ([isOutputPatch] false oder Typ fehlt), unbekannter Attributname,
 *    Attribut ohne Kanal am Patch (engine wirft IllegalArgumentException), NaN/Unendlich, kein oneof gesetzt.
 *  - Werte werden auf 0..1 begrenzt; die GUI-Werte werden gemerkt (Quelle GUI), damit [initialView]
 *    sie nach jedem Verbinden wieder anzeigt (der Master ist die Wahrheit).
 *  - Andere Quellen in der Engine bleiben erhalten und werden mit HTP/LTP gemischt.
 *  - [publishAll] sendet für jedes Universum mit Ausgabe-Patches genau einen Rahmen, aufsteigend.
 *  - Thread-sicher: Der Zugriff auf Engine und gemerkte Werte läuft unter einem Lock
 *    (die Engine selbst ist nicht thread-sicher). [output] darf nicht blockieren.
 */
class GuiBridge(
    private val engine: ValueEngine,
    private val output: OutputLink,
) : GuiLinkHandler {
    // TODO: Zustand: lock + Map<Pair<Int, Attribute>, Float> der von der GUI gesetzten (begrenzten) Werte.
    val stats = BridgeStats()
    val guiValues = mutableMapOf<Pair<Int, Attribute>, Float>()
    val lock = Any()



    /** Schickt nach dem Laden einer Show den Stand aller Universen einmal an die Ausgabe (Standardwerte!). */
    fun publishAll() {
        val framesToSend: List<Pair<Int, ByteArray>> = synchronized(lock){
            engine.show.patchList
                .filter { patch -> isOutputPatch(patch) }
                .map { patch -> patch.universe }
                .distinct()
                .sorted()
                .map { showUniverse ->
                    linkUniverseOf(showUniverse) to engine.frame(showUniverse)
                }
        }

        for ((linkUniverse, frame) in framesToSend) {
            output.sendFrame(linkUniverse, frame)
        }
    }

    override fun initialView(): MasterToGui {
        // TODO: buildShowView(engine.show) { patch, attribute -> gemerkter GUI-Wert }
        return synchronized(lock){
            buildShowView(engine.show){
                patchId, attribute ->
                guiValues[patchId to attribute]

            }
        }
    }

    override fun onCommand(command: GuiToMaster) {
        // TODO: command.msgCase prüfen (SET_VALUE), Argumente prüfen, unter dem Lock engine.setValue,
        //       Wert merken, Rahmen berechnen; AUSSERHALB oder innerhalb des Locks senden (nicht blockierend).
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

        val frameToSend: Pair<Int, ByteArray>? = synchronized(lock){
            val patch= engine.show.patchList.find { it.id == cmd.patchId }
            val hasValidType = patch != null  &&
                    engine.show.fixtureTypesList.any{it.id == patch.fixtureTypeId}

            if(patch == null || !isOutputPatch(patch) || !hasValidType){
                stats.commandsRejected++
                return@synchronized null
            }

            try {
                engine.setValue(GUI_SOURCE_ID, cmd.patchId, attribute, clampedValue)
            }catch (e: IllegalArgumentException){
                stats.commandsRejected++
                return@synchronized null
            }

            guiValues[cmd.patchId to attribute] = clampedValue
            stats.commandsApplied++

            linkUniverseOf(patch.universe) to engine.frame(patch.universe)
        }

        if (frameToSend != null){
            output.sendFrame(frameToSend.first, frameToSend.second)
        }
    }
}
