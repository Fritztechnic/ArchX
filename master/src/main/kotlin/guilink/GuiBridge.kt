package archx.master.guilink

import archx.guilink.proto.CueInfo
import archx.guilink.proto.DeleteCue
import archx.guilink.proto.GuiToMaster
import archx.guilink.proto.MasterState
import archx.guilink.proto.MasterToGui
import archx.guilink.proto.PlaybackCommand
import archx.guilink.proto.PlaybackState
import archx.guilink.proto.RecordCue
import archx.guilink.proto.SetMaster
import archx.guilink.proto.SetValue
import archx.guilink.proto.ValueChanged
import archx.master.dmxlink.OutputLink
import archx.master.playback.Playback
import archx.master.playback.PlaybackDeck
import dev.archx.master.ValueEngine
import dev.archx.schema.Attribute
import dev.archx.schema.CueTrigger
import dev.archx.schema.Showfile
import dev.archx.schema.cue
import dev.archx.schema.cueValue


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
 *  - Werte werden auf 0..1 begrenzt. [initialView] zeigt nach jedem Verbinden den Stand, der wirklich ausgegeben wird
 *    (der Master ist die Wahrheit).
 *  - SetMaster ändert Grand Master und Blackout und sendet alle Universen neu.
 *  - Cuelisten: PlaybackCommand startet Cues, [tick] rechnet die Übergänge weiter. RecordCue nimmt die Werte auf,
 *    die die GUI gerade hält; ClearValues lässt sie los. Was sich dadurch an anderen Reglern ändert, holt [takeUpdates].
 *    Eigene Werte bekommt die GUI nie zurück.
 *  - Andere Quellen in der Engine bleiben erhalten und werden mit HTP/LTP gemischt.
 *  - [publishAll] sendet für jedes Universum mit Ausgabe-Patches genau einen Rahmen, aufsteigend.
 *  - Thread-sicher: Der Zugriff auf Engine und gemerkte Werte läuft unter einem Lock
 *    (die Engine selbst ist nicht thread-sicher). Auch gesendet wird darunter, damit die Rahmen in der
 *    Reihenfolge der Befehle ankommen; [output] darf deshalb nicht blockieren.
 */
class GuiBridge(
    private val engine: ValueEngine,
    private val output: OutputLink,
    private val clock: () -> Long = System::nanoTime,
    private val requestSave: () -> Boolean = { false },
) : GuiLinkHandler {
    val stats = BridgeStats()
    private val guiValues = mutableMapOf<Target, Float>()
    private val lock = Any()
    private val deck = PlaybackDeck(engine.show.cueListsList, engine)

    // Was die GUI noch nicht weiß, siehe takeUpdates().
    private val changedTargets = LinkedHashSet<Target>()
    private val changedLists = sortedSetOf<Int>()

    /** Zählt jede Änderung am Inhalt der Show (nicht an Reglern). Damit erkennt man, ob gespeichert werden muss. */
    @Volatile var showRevision = 0L
        private set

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
            buildShowView(engine.show){ patchId, cell, attribute -> engine.value(patchId, attribute, cell) }
        }
    }

    override fun initialMessages(): List<MasterToGui> = synchronized(lock){
        // Ab hier kennt die GUI den ganzen Stand, ältere Änderungen braucht sie nicht mehr.
        changedTargets.clear()
        changedLists.clear()
        listOf(initialView(), masterState()) + deck.all.map(::playbackState)
    }

    private fun masterState(): MasterToGui = MasterToGui.newBuilder()
        .setMasterState(MasterState.newBuilder().setGrandMaster(engine.grandMaster).setBlackout(engine.blackout))
        .build()

    /** Rechnet laufende Übergänge weiter und sendet die betroffenen Universen. Mehrmals pro Sekunde aufrufen. */
    fun tick() {
        synchronized(lock){
            for ((listId, targets) in deck.tick(clock())) {
                changedLists += listId
                targets.mapTo(changedTargets) { Target(it.patchId, it.cell, it.attribute) }
                publish(targets.map { it.patchId })
            }
        }
    }

    /**
     * Alles, was sich seit dem letzten Aufruf ohne Zutun der GUI geändert hat. Je Regler nur der neueste Wert:
     * wie oft gesendet wird, bestimmt der Aufrufer und nicht die Rechenrate der Übergänge.
     */
    fun takeUpdates(): List<MasterToGui> = synchronized(lock){
        val updates = changedTargets.mapNotNull(::valueChanged) + changedLists.mapNotNull { deck[it] }.map(::playbackState)
        changedTargets.clear()
        changedLists.clear()
        updates
    }

    /** Die Show mit allen inzwischen aufgenommenen Cues. */
    fun currentShow(): Showfile = synchronized(lock){
        engine.show.toBuilder().clearCueLists().addAllCueLists(deck.lists).build()
    }

    /** Sendet die Universen dieser Patches, jedes einmal. Nur unter dem Lock aufrufen. */
    private fun publish(patchIds: Iterable<Int>) {
        patchIds.mapNotNullTo(sortedSetOf()) { id -> engine.patch(id)?.takeIf(::isOutputPatch)?.universe }
            .forEach { universe -> output.sendFrame(linkUniverseOf(universe), engine.frame(universe)) }
    }

    private fun valueChanged(t: Target): MasterToGui? {
        val name = AttributeNames.nameOf(t.attribute) ?: return null
        val value = engine.value(t.patchId, t.attribute, t.cell) ?: engine.defaultValue(t.patchId, t.attribute, t.cell)
        return MasterToGui.newBuilder().setValueChanged(
            ValueChanged.newBuilder().setPatchId(t.patchId).setCell(t.cell).setAttribute(name).setValue(value),
        ).build()
    }

    private fun playbackState(playback: Playback): MasterToGui {
        val state = PlaybackState.newBuilder()
            .setCueListId(playback.list.id)
            .setName(playback.list.name)
            .setCurrent(playback.current?.number ?: 0)
            .setNext(playback.next?.number ?: 0)
            .setRunning(playback.isRunning)
        for (cue in playback.list.cuesList) {
            val info = CueInfo.newBuilder()
                .setNumber(cue.number).setName(cue.name).setFadeMs(cue.fadeMs).setDelayMs(cue.delayMs)
            if (cue.trigger == CueTrigger.CUE_TRIGGER_FOLLOW) info.followMs = cue.followMs
            state.addCues(info)
        }
        return MasterToGui.newBuilder().setPlaybackState(state).build()
    }

    override fun onCommand(command: GuiToMaster) {
        synchronized(lock){
            val applied = when (command.msgCase) {
                GuiToMaster.MsgCase.SET_VALUE -> setValue(command.setValue)
                GuiToMaster.MsgCase.SET_MASTER -> setMaster(command.setMaster)
                GuiToMaster.MsgCase.PLAYBACK -> playback(command.playback)
                GuiToMaster.MsgCase.RECORD_CUE -> recordCue(command.recordCue)
                GuiToMaster.MsgCase.DELETE_CUE -> deleteCue(command.deleteCue)
                GuiToMaster.MsgCase.CLEAR_VALUES -> clearValues()
                GuiToMaster.MsgCase.SAVE_SHOW -> requestSave()
                else -> false
            }
            if (applied) stats.commandsApplied++ else stats.commandsRejected++
        }
    }

    private fun setValue(cmd: SetValue): Boolean {
        if (!cmd.value.isFinite()) return false
        val attribute = AttributeNames.attributeFromName(cmd.attribute) ?: return false
        val patch = engine.patch(cmd.patchId) ?: return false
        if (!isOutputPatch(patch)) return false

        val value = cmd.value.coerceIn(0f, 1f)
        try {
            engine.setValue(GUI_SOURCE_ID, patch.id, attribute, value, cmd.cell)
        } catch (_: IllegalArgumentException) {
            return false
        }
        val target = Target(patch.id, cmd.cell, attribute)
        guiValues[target] = value
        changedTargets -= target   // Diesen Regler hält jetzt die GUI, sie braucht seinen Wert nicht zurück.
        // Unter dem Lock senden: sonst könnte ein älterer Rahmen einen neueren überholen.
        output.sendFrame(linkUniverseOf(patch.universe), engine.frame(patch.universe))
        return true
    }

    private fun setMaster(cmd: SetMaster): Boolean {
        if (cmd.hasGrandMaster() && !cmd.grandMaster.isFinite()) return false
        if (cmd.hasGrandMaster()) engine.grandMaster = cmd.grandMaster
        if (cmd.hasBlackout()) engine.blackout = cmd.blackout
        publishAll()
        return true
    }

    private fun playback(cmd: PlaybackCommand): Boolean {
        val playback = deck[cmd.cueListId] ?: return false
        val applied = when (cmd.action) {
            PlaybackCommand.Action.GO -> playback.go(clock())
            PlaybackCommand.Action.BACK -> playback.back(clock())
            PlaybackCommand.Action.GOTO -> playback.goTo(cmd.cueNumber, clock())
            PlaybackCommand.Action.RELEASE -> {
                val released = playback.release()
                released.mapTo(changedTargets) { Target(it.patchId, it.cell, it.attribute) }
                publish(released.map { it.patchId })
                true
            }
            else -> false
        }
        if (applied) {
            changedLists += playback.list.id
            tick()   // Cues ohne Zeit wirken sofort, nicht erst beim nächsten Takt.
        }
        return applied
    }

    private fun recordCue(cmd: RecordCue): Boolean {
        val times = listOf(cmd.number, cmd.fadeMs, cmd.delayMs, cmd.followMs)
        if (cmd.cueListId < 1 || times.any { it < 0 } || guiValues.isEmpty()) return false
        val cue = cue {
            number = cmd.number
            name = cmd.name
            fadeMs = cmd.fadeMs
            delayMs = cmd.delayMs
            if (cmd.hasFollowMs()) {
                trigger = CueTrigger.CUE_TRIGGER_FOLLOW
                followMs = cmd.followMs
            }
            values += guiValues.map { (target, level) ->
                cueValue {
                    patchId = target.patchId
                    cell = target.cell
                    attribute = target.attribute
                    value = level
                }
            }
        }
        try {
            deck.record(cmd.cueListId, cue)
        } catch (_: ArithmeticException) {
            return false   // hinter der höchsten Nummer ist kein Platz mehr
        }
        listEdited(cmd.cueListId)
        return true
    }

    private fun deleteCue(cmd: DeleteCue): Boolean {
        if (!deck.delete(cmd.cueListId, cmd.number)) return false
        listEdited(cmd.cueListId)
        return true
    }

    private fun listEdited(listId: Int) {
        changedLists += listId
        showRevision++
    }

    private fun clearValues(): Boolean {
        val released = guiValues.keys.toList()
        for (t in released) engine.clearValue(GUI_SOURCE_ID, t.patchId, t.attribute, t.cell)
        guiValues.clear()
        changedTargets += released
        publish(released.map { it.patchId })
        return true
    }
}
