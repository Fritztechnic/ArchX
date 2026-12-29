package archx.master.guilink

import archx.guilink.proto.CueInfo
import archx.guilink.proto.CueListData
import archx.guilink.proto.DeleteCue
import archx.guilink.proto.DeleteCueList
import archx.guilink.proto.GroupMaster
import archx.guilink.proto.GuiToMaster
import archx.guilink.proto.Highlight
import archx.guilink.proto.MasterState
import archx.guilink.proto.MasterToGui
import archx.guilink.proto.PatchResult
import archx.guilink.proto.PlaybackCommand
import archx.guilink.proto.PlaybackState
import archx.guilink.proto.RecordCue
import archx.guilink.proto.ReleaseValue
import archx.guilink.proto.Session
import archx.guilink.proto.SetConsoleData
import archx.guilink.proto.SetGroupMasters
import archx.guilink.proto.SetListLevel
import archx.guilink.proto.SetMaster
import archx.guilink.proto.SetPatch
import archx.guilink.proto.SetTempo
import archx.guilink.proto.SetValue
import archx.guilink.proto.TargetRef
import archx.guilink.proto.ValueChanged
import archx.master.dmxlink.OutputLink
import archx.master.playback.BPM_RANGE
import archx.master.playback.CueTarget
import archx.master.playback.DEFAULT_BPM
import archx.master.playback.Playback
import archx.master.playback.PlaybackDeck
import archx.master.playback.Tempo
import archx.master.playback.offset
import dev.archx.master.FixtureRef
import dev.archx.master.ValueEngine
import dev.archx.schema.Attribute
import dev.archx.schema.CueTrigger
import dev.archx.schema.Effect
import dev.archx.schema.FixtureType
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
 *  - Mit `override` gilt ein Wert der GUI vor allen Cuelisten (Programmer), auch mit Effekt; ReleaseValue lässt ihn los.
 *  - Gruppen-Master, Flash, Highlight und Tempo gelten für die ganze Ausgabe. Flash und Highlight enden mit der
 *    Verbindung ([onDisconnected]): niemand soll mit gedrückter Taste hängen bleiben.
 *  - PutCueList und DeleteCueList ändern ganze Listen, laufende spielen weiter. SetPatch ersetzt den Patch oder
 *    lässt ihn unverändert und nennt den Grund.
 *  - Nach dem Verbinden bekommt die GUI mit `session` alles, um dort weiterzumachen, wo sie aufgehört hat.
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
    private val canSave: () -> Boolean = { false },
    private val requestSave: () -> Boolean = { false },
    private val library: () -> List<FixtureType> = { emptyList() },
) : GuiLinkHandler {
    val stats = BridgeStats()
    private val guiValues = mutableMapOf<Target, Held>()
    private val lock = Any()
    private val deck = PlaybackDeck(engine.show.cueListsList, engine)
    private val tempo = Tempo(engine.show.bpm.takeIf { it > 0 } ?: DEFAULT_BPM)
    private var consoleData = engine.show.consoleData
    private var groups = emptyList<GroupMaster>()

    // Was die GUI noch nicht weiß, siehe takeUpdates().
    private val answers = mutableListOf<MasterToGui>()
    private val changedTargets = LinkedHashSet<Target>()
    private val toldRevisions = HashMap<Int, Long>()     // Stand jeder Cueliste, den die GUI kennt

    /** Zählt jede Änderung am Inhalt der Show (nicht an Reglern). Damit erkennt man, ob gespeichert werden muss. */
    @Volatile var showRevision = 0L
        private set

    /** Zelle 0 = die gemeinsamen Kanäle des Fixtures. */
    private data class Target(val patchId: Int, val cell: Int, val attribute: Attribute)

    /** Ein Wert, den die GUI hält. Mit [effect] schwingt er darum. */
    private class Held(val value: Float, val override: Boolean, val effect: Effect?, val source: String)

    /** Schickt nach dem Laden einer Show den Stand aller Universen einmal an die Ausgabe (Standardwerte!). */
    fun publishAll() {
        synchronized(lock){
            universes(engine.show).forEach { universe -> output.sendFrame(linkUniverseOf(universe), engine.frame(universe)) }
        }
    }

    /** Alle Universen, die diese Show ausgibt. */
    fun usedUniverses(): Set<Int> = synchronized(lock){ universes(engine.show) }

    /** Gibt der laufenden Show einen anderen Namen. Zählt nicht als Änderung. */
    fun rename(name: String) = synchronized(lock){ engine.replaceShow(engine.show.toBuilder().setName(name).build()) }

    private fun universes(show: Showfile) = show.patchList.filter(::isOutputPatch).mapTo(sortedSetOf()) { it.universe }

    override fun initialView(): MasterToGui {
        return synchronized(lock){
            buildShowView(engine.show){ patchId, cell, attribute -> engine.value(patchId, attribute, cell) }
        }
    }

    override fun initialMessages(): List<MasterToGui> = synchronized(lock){
        // Ab hier kennt die GUI den ganzen Stand, ältere Änderungen braucht sie nicht mehr.
        letGo()
        answers.clear()
        changedTargets.clear()
        deck.all.forEach { toldRevisions[it.list.id] = it.revision }
        listOf(initialView(), masterState(), session()) + deck.all.map(::playbackState) +
            listOfNotNull(library().takeIf { it.isNotEmpty() }?.let(::libraryMessage))
    }

    override fun onDisconnected() = synchronized(lock){ letGo() }

    /** Beendet, was nur gilt, solange jemand eine Taste drückt. */
    private fun letGo() {
        if (engine.flashed.isEmpty() && engine.highlighted.isEmpty()) return
        groups = groups.map { it.toBuilder().setFlash(false).build() }
        engine.flashed = emptySet()
        engine.highlighted = emptySet()
        publishAll()
    }

    private fun masterState(): MasterToGui = MasterToGui.newBuilder()
        .setMasterState(
            MasterState.newBuilder().setGrandMaster(engine.grandMaster).setBlackout(engine.blackout)
                .addAllGroups(groups).setBpm(tempo.bpm),
        )
        .build()

    private fun session(): MasterToGui = MasterToGui.newBuilder()
        .setSession(
            Session.newBuilder()
                .setShowName(engine.show.name).setCanSave(canSave()).setConsoleData(consoleData)
                .addAllCueLists(deck.lists.map(::linkCueList))
                .addAllProgrammer(guiValues.mapNotNull { (t, held) ->
                    linkValue(t.patchId, t.cell, t.attribute, held.value, held.effect, held.source)?.toBuilder()?.setOverride(held.override)?.build()
                })
                .setPatch(patchView(engine.show)),
        )
        .build()

    /** Rechnet laufende Übergänge weiter und sendet die betroffenen Universen. Mehrmals pro Sekunde aufrufen. */
    fun tick() {
        synchronized(lock){
            val beat = tempo.advance(clock())
            val moving = guiValues.filterValues { it.effect != null }
            moving.forEach { (target, held) -> apply(target, held, beat) }
            changedTargets += moving.keys
            changed(deck.tick(clock(), beat), others = moving.keys)
        }
    }

    /**
     * Antworten auf Befehle und alles, was sich seit dem letzten Aufruf ohne Zutun der GUI geändert hat. Je Regler nur der neueste Wert:
     * wie oft gesendet wird, bestimmt der Aufrufer und nicht die Rechenrate der Übergänge.
     */
    fun takeUpdates(): List<MasterToGui> = synchronized(lock){
        val news = deck.all.filter { toldRevisions.put(it.list.id, it.revision) != it.revision }
        val updates = answers + changedTargets.mapNotNull(::valueChanged) + news.map(::playbackState)
        answers.clear()
        changedTargets.clear()
        updates
    }

    /** Die Show, wie sie jetzt gespeichert werden soll: mit Cuelisten, Tempo und den Daten der GUI. */
    fun currentShow(): Showfile = synchronized(lock){
        engine.show.toBuilder().clearCueLists().addAllCueLists(deck.lists).setBpm(tempo.bpm).setConsoleData(consoleData).build()
    }

    /** Nach einer Änderung durch Cuelisten: sendet die Universen und merkt vor, was die GUI erfahren muss. */
    private fun changed(targets: Iterable<CueTarget>, others: Iterable<Target> = emptyList()) {
        val moved = targets.map { Target(it.patchId, it.cell, it.attribute) }
        // Was die GUI fest darüberlegt, sieht für sie unverändert aus.
        moved.filterTo(changedTargets) { t -> guiValues[t].let { it == null || !it.override || it.effect != null } }
        publish((moved + others).map { it.patchId })
    }

    private fun apply(t: Target, held: Held, beat: Double) {
        val value = if (held.effect == null) held.value else (held.value + held.effect.offset(beat)).coerceIn(0f, 1f)
        engine.setValue(GUI_SOURCE_ID, t.patchId, t.attribute, value, t.cell, keepOrder = held.effect != null, override = held.override)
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
            .setElapsedMs(playback.elapsedMs(clock()).coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
            .setDelayMs(playback.delayMs)
            .setFadeMs(playback.fadeMs)
            .setPaused(playback.isPaused)
            .setLevel(playback.level)
            .setReleasing(playback.isReleasing)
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
                GuiToMaster.MsgCase.RELEASE_VALUE -> releaseValue(command.releaseValue)
                GuiToMaster.MsgCase.SET_GROUP_MASTERS -> setGroupMasters(command.setGroupMasters)
                GuiToMaster.MsgCase.HIGHLIGHT -> highlight(command.highlight)
                GuiToMaster.MsgCase.PUT_CUE_LIST -> putCueList(command.putCueList)
                GuiToMaster.MsgCase.DELETE_CUE_LIST -> deleteCueList(command.deleteCueList)
                GuiToMaster.MsgCase.SET_LIST_LEVEL -> setListLevel(command.setListLevel)
                GuiToMaster.MsgCase.SET_TEMPO -> setTempo(command.setTempo)
                GuiToMaster.MsgCase.SET_CONSOLE_DATA -> setConsoleData(command.setConsoleData)
                GuiToMaster.MsgCase.SET_PATCH -> setPatch(command.setPatch)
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

        val effect = if (cmd.hasEffect()) showEffect(cmd.effect) ?: return false else null
        val held = Held(cmd.value.coerceIn(0f, 1f), cmd.override, effect, cmd.source)
        val target = Target(patch.id, cmd.cell, attribute)
        if (!engine.hasTarget(patch.id, attribute, cmd.cell)) return false
        engine.clearValue(GUI_SOURCE_ID, patch.id, attribute, cmd.cell)   // Der neue Wert ist der jüngste (LTP).
        apply(target, held, tempo.beat)
        guiValues[target] = held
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
                changed(playback.release(cmd.fadeMs, clock()))
                true
            }
            PlaybackCommand.Action.PAUSE -> playback.pause(clock())
            PlaybackCommand.Action.RESUME -> playback.resume(clock())
            else -> false
        }
        if (applied) tick()   // Cues ohne Zeit wirken sofort, nicht erst beim nächsten Takt.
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
            values += guiValues.map { (target, held) ->
                cueValue {
                    patchId = target.patchId
                    cell = target.cell
                    attribute = target.attribute
                    value = held.value
                    source = held.source
                    if (held.effect != null) effect = held.effect
                }
            }
        }
        try {
            deck.record(cmd.cueListId, cue)
        } catch (_: ArithmeticException) {
            return false   // hinter der höchsten Nummer ist kein Platz mehr
        }
        showRevision++
        return true
    }

    private fun deleteCue(cmd: DeleteCue): Boolean {
        if (!deck.delete(cmd.cueListId, cmd.number)) return false
        showRevision++
        return true
    }

    private fun putCueList(cmd: CueListData): Boolean {
        val list = showCueList(cmd) ?: return false
        if (deck[list.id]?.list == list) return true
        changed(deck.put(list))
        showRevision++
        return true
    }

    private fun deleteCueList(cmd: DeleteCueList): Boolean {
        changed(deck.remove(cmd.cueListId, clock()) ?: return false)
        toldRevisions -= cmd.cueListId
        showRevision++
        return true
    }

    private fun setListLevel(cmd: SetListLevel): Boolean {
        val playback = deck[cmd.cueListId] ?: return false
        if (!cmd.level.isFinite()) return false
        changed(playback.setLevel(cmd.level))
        return true
    }

    private fun setTempo(cmd: SetTempo): Boolean {
        if (cmd.bpm !in BPM_RANGE) return false
        if (cmd.bpm != tempo.bpm) showRevision++
        tempo.bpm = cmd.bpm
        return true
    }

    private fun setConsoleData(cmd: SetConsoleData): Boolean {
        if (cmd.data != consoleData) showRevision++
        consoleData = cmd.data
        return true
    }

    private fun setGroupMasters(cmd: SetGroupMasters): Boolean {
        if (cmd.groupsList.any { !it.level.isFinite() }) return false
        groups = cmd.groupsList
        val levels = HashMap<FixtureRef, Float>()
        for (group in groups) for (target in group.targetsList.distinct()) levels.merge(target.ref, group.level.coerceIn(0f, 1f), Float::times)
        engine.levels = levels
        engine.flashed = groups.filter { it.flash }.flatMapTo(HashSet()) { g -> g.targetsList.map { it.ref } }
        publishAll()
        return true
    }

    private fun highlight(cmd: Highlight): Boolean {
        engine.highlighted = cmd.targetsList.mapTo(HashSet()) { it.ref }
        publishAll()
        return true
    }

    private val TargetRef.ref get() = FixtureRef(patchId, cell)

    /** Die Antwort geht immer raus, auch bei einem Fehler: die GUI zeigt dann wieder, was wirklich gilt. */
    private fun setPatch(cmd: SetPatch): Boolean {
        val before = engine.show
        val error = try {
            engine.replaceShow(withPatch(before, cmd.patchList, library()))
            null
        } catch (e: IllegalArgumentException) {
            e.message ?: "Der Patch ist ungültig"
        }
        if (error == null) {
            deck.retainTargets()
            guiValues.keys.removeIf { !engine.hasTarget(it.patchId, it.attribute, it.cell) }
            // Wo nichts mehr steht, bliebe sonst das letzte Bild stehen.
            val left = universes(before) - universes(engine.show)
            left.forEach { output.sendFrame(linkUniverseOf(it), engine.frame(it)) }
            publishAll()
            if (engine.show != before) showRevision++
            changedTargets.clear()
            answers += initialView()
        }
        answers += MasterToGui.newBuilder()
            .setPatchResult(PatchResult.newBuilder().setError(error.orEmpty()).setPatch(patchView(engine.show))).build()
        return error == null
    }

    private fun releaseValue(cmd: ReleaseValue): Boolean {
        val attribute = AttributeNames.attributeFromName(cmd.attribute) ?: return false
        val target = Target(cmd.patchId, cmd.cell, attribute)
        guiValues.remove(target) ?: return false
        engine.clearValue(GUI_SOURCE_ID, target.patchId, target.attribute, target.cell)
        changedTargets += target
        publish(listOf(target.patchId))
        return true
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
