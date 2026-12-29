package archx.gui.panel

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import archx.gui.guilink.CueListData
import archx.gui.guilink.GroupMasterData
import archx.gui.guilink.GuiCommand
import archx.gui.guilink.GuiLinkListener
import archx.gui.guilink.MasterEvent
import archx.gui.guilink.OutputSettings
import archx.gui.guilink.PlayAction
import archx.gui.guilink.ShowAction
import archx.gui.guilink.Target
import archx.gui.guilink.ValueData
import java.util.concurrent.ConcurrentLinkedQueue

/**
 * Hält Oberfläche und Master auf demselben Stand.
 *
 * Was der Master schickt, kommt im Netzwerk-Thread an und wartet, bis [tick] es im UI-Thread abarbeitet. In die andere
 * Richtung meldet niemand Änderungen an Gruppen oder Cuelisten: [tick] vergleicht mit dem, was der Master zuletzt bekam,
 * und schickt den Unterschied. So gehen auch Rückgängig, Einfügen und geänderte Presets mit.
 *
 * Nach dem ersten Verbinden gilt der Stand des Masters. Reißt die Verbindung ab, kann man weiterarbeiten: hat der Master
 * danach noch den Stand von vorher, bekommt er die Änderungen. Sonst gilt seiner, und Rückgängig holt den eigenen zurück.
 */
class MasterDesk(private val send: (GuiCommand) -> Boolean) : Desk, GuiLinkListener {
    /** Alles, was mit dem Master abgeglichen wird. */
    class Parts(
        val model: FaderPanelModel, val programmer: Programmer, val gm: GrandMaster, val groups: GroupStore, val cues: CueStore,
        val presets: PresetStore, val playback: PlaybackEngine, val shows: ShowStore, val history: History, val say: (text: String, error: Boolean) -> Unit,
    )

    val patch = MasterPatchService { free && send(GuiCommand.SetPatch(it)) }

    /** Der Master hat seinen ganzen Stand geschickt. Ein alter oder nachgemachter tut das nie und bekommt nur Werte. */
    var known by mutableStateOf(false)
        private set
    var canSave by mutableStateOf(false)
        private set

    /** Antwort auf [askShows]. */
    var folder by mutableStateOf<MasterEvent.ShowList?>(null)
        private set

    /** Wohin die DMX-Ausgabe sendet. Null = der Master ist weg oder kann davon nichts erzählen. */
    var output by mutableStateOf<MasterEvent.OutputState?>(null)
        private set
    /** Steht aus, bis die DMX-Ausgabe geantwortet hat. */
    var wantedOutput by mutableStateOf<OutputSettings?>(null)
        private set

    private var parts: Parts? = null
    private val inbox = ConcurrentLinkedQueue<(Parts) -> Unit>()
    private var now = 0L

    /** Ab hier darf gesendet werden, vorher könnte es den Stand des Masters überschreiben. */
    private var live = false
    /** Wartet auf die Antwort zu [change]. Bis dahin geht nur Grand Master und Blackout raus: alles andere könnte schon in der neuen Show landen. */
    private var changing: ((String?) -> Unit)? = null
    private val free get() = live && changing == null
    private var opened: String? = null
    private var view: MasterEvent.ShowView? = null
    private var viewAt = 0L
    private var met = false
    private var saving = false

    // was der Master hat
    private val held = HashMap<Channel, ValueData>()
    private val lists = HashMap<Int, CueListData>()
    private var console = ""
    private val levels = HashMap<Int, Float>()
    private var masters: Pair<Float, Boolean>? = null
    private var groupMasters = emptyList<GroupMasterData>()
    private var highlight = emptySet<Int>()
    private var bpm = 0

    // unsere Fassung davon, zum Vergleichen
    private val mine = HashMap<Int, CueListData>()
    private val encoded = HashMap<Int, Pair<Cuelist, CueListData>>()
    private var encodedPresets: List<Preset>? = null

    fun attach(p: Parts) { parts = p }

    override fun onConnected() { inbox += ::connected }
    override fun onDisconnected() { inbox += { p -> live = false; saving = false; p.model.setConnected(false); output = null; wantedOutput = null; answer("Die Verbindung zum Master ist abgerissen") } }
    override fun onEvent(event: MasterEvent) { inbox += { p -> take(p, event) } }

    private fun connected(p: Parts) {
        live = false; view = null
        // beides endet beim Master mit der Verbindung
        highlight = emptySet()
        levels.clear()
        p.model.setConnected(true)
    }

    private fun take(p: Parts, e: MasterEvent) {
        when (e) {
            // Große Shows kommen in Teilen und der Patch erst danach, also noch warten
            is MasterEvent.ShowView -> { view = e; viewAt = now }
            is MasterEvent.ValueChanged -> cellId(e.patchId, e.cell).let { id -> if (!p.programmer.holds(id, e.attribute)) p.model.onRemoteValueChanged(id, e.attribute, e.value) }
            is MasterEvent.MasterState -> {
                masters = e.level to e.blackout; groupMasters = e.groups; bpm = e.bpm
                if (!met) { p.gm.adopt(e.level, e.blackout, e.groups.associate { it.name to it.level }); p.playback.changeBpm(e.bpm) }
            }
            is MasterEvent.Session -> welcome(p, e)
            is MasterEvent.PlaybackState -> {
                if (levels.put(e.list, levels[e.list] ?: e.level) == null) p.playback.adoptLevel(e.list, e.level)
                p.playback.follow(e, now)
            }
            is MasterEvent.ShowSaved -> {
                if (e.error.isNotEmpty()) p.say("Show nicht gespeichert: ${e.error}", true) else if (saving) p.say("„${p.shows.name}“ gespeichert", false)
                saving = false
                if (folder != null) askShows(again = true)
            }
            is MasterEvent.ShowList -> folder = e
            is MasterEvent.ShowOpened -> opened(p, e)
            is MasterEvent.FixtureLibrary -> patch.offer(e.types)
            is MasterEvent.OutputState -> outputChanged(p, e)
            is MasterEvent.PatchResult -> {
                patch.answered(e.patch, e.error.isNotEmpty())
                if (e.error.isNotEmpty()) p.say("Patch nicht übernommen: ${e.error}", true)
                show(p)
                // neue Adressen und Typen: dem Master alles noch einmal sagen
                held.clear()
                p.programmer.resend()
            }
        }
    }

    private fun opened(p: Parts, e: MasterEvent.ShowOpened) {
        if (e.error.isEmpty()) {
            if (e.action == ShowAction.SAVE_AS) { p.shows.rename(e.name); canSave = true; p.say("„${e.name}“ gespeichert", false) }
            else {
                // Gleich kommt der ganze Stand der anderen Show. Er ist gewollt, also ersetzt er unseren ohne Rückfrage.
                live = false; met = false; view = null
                highlight = emptySet()
                levels.clear()
                opened = e.name
            }
        }
        answer(e.error.ifEmpty { null })
        // was beim Warten liegen blieb
        if (live) catchUp(p)
    }

    private fun outputChanged(p: Parts, now: MasterEvent.OutputState) {
        val before = output
        output = now
        val wanted = wantedOutput
        when {
            wanted != null && (now.settings == wanted || now.error.isNotEmpty() || !now.connected) -> {
                wantedOutput = null
                if (now.error.isEmpty() && now.connected) p.say("DMX-Ausgabe umgestellt", false)
            }
            before == null -> {}
            // Beides sieht man am Pult sonst nur daran, dass die Lampen nicht mehr folgen
            before.connected && !now.connected -> p.say("Die DMX-Ausgabe läuft nicht mehr", true)
            !before.failing && now.failing -> p.say("Das Netzwerk nimmt kein DMX mehr an", true)
        }
    }

    /** Schickt die DMX-Ausgabe woandershin. Null, wenn die Bitte raus ist, die Antwort steht danach in [output]. */
    fun changeOutput(to: OutputSettings): String? {
        if (!send(GuiCommand.SetOutput(to))) return "Keine Verbindung zum Master"
        wantedOutput = to
        return null
    }

    private fun answer(error: String?) { val done = changing ?: return; changing = null; done(error) }

    private fun catchUp(p: Parts) {
        p.programmer.resend()
        for (k in held.keys.toList()) if (!p.programmer.has(k.first, k.second) || p.programmer.blind) release(k)
    }

    private fun show(p: Parts) {
        val v = view ?: return
        view = null
        p.model.applyShowView(withCells(patch.complete(v.fixtures)))
        p.programmer.reassert()
    }

    private fun welcome(p: Parts, s: MasterEvent.Session) {
        val programmer = s.programmer.associateBy(::channelOf)
        // der Programmer steht nicht in der Showdatei, nach einem Neustart des Masters ist er leer
        val same = met && (programmer == held || programmer.isEmpty()) && s.cueLists.associateBy { it.id } == lists && s.consoleData == console
        patch.reset(s.patch)
        show(p)
        held.clear(); held.putAll(programmer)
        lists.clear(); s.cueLists.associateByTo(lists) { it.id }
        canSave = s.canSave
        known = true
        live = true
        if (same) p.shows.rename(s.showName)
        else {
            if (met) p.history.note()
            console = s.consoleData
            p.playback.forget()
            p.shows.adopt(s.showName, s.consoleData, s.cueLists.map { cuelistOf(it, p.cues::newId) })
            p.groups.retain(p.model.fixtures.mapTo(HashSet()) { it.patchId })
            p.shows.settle()
            mine.clear(); encoded.clear()
            for (l in p.cues.lists) mine[l.id] = encode(p, l)
            p.programmer.adopt(programmer.mapValues { lookOf(it.value) })
            if (met) p.say("Der Master hat inzwischen einen anderen Stand, der gilt jetzt. Mit Strg+Z kommt deiner zurück.", false) else p.history.reset()
        }
        met = true
        catchUp(p)
        opened?.let { p.say("„$it“ geöffnet", false) }
        opened = null
    }

    /** Bis zu diesem Punkt Eingetroffenes übernehmen und eigene Änderungen abschicken. Nur aus dem UI-Thread. */
    fun tick(ms: Long) {
        val p = parts ?: return
        now = ms
        while (true) (inbox.poll() ?: break)(p)
        // ein Master ohne Session
        if (!live && view != null && ms - viewAt > 500) { show(p); live = true; p.programmer.resend() }
        sync(p)
    }

    /** Vor dem Beenden: auch das Letzte noch abschicken. */
    fun finish() {
        val p = parts ?: return
        p.shows.save()
        sync(p)
    }

    private fun sync(p: Parts) {
        if (!live || !known) return
        touch()
        if (free) syncLists(p)
    }

    override fun touch() {
        val p = parts ?: return
        if (!live || !known) return
        val m = p.gm.level to p.gm.blackout
        if (m != masters && send(GuiCommand.SetMaster(m.first, m.second))) masters = m
        if (!free) return
        val g = p.gm.masters()
        if (g != groupMasters && send(GuiCommand.SetGroupMasters(g))) groupMasters = g
        val h = p.programmer.highlighted
        if (h != highlight && send(GuiCommand.Highlight(h.map(::targetOf)))) highlight = h
        if (p.playback.bpm != bpm && send(GuiCommand.SetTempo(p.playback.bpm))) bpm = p.playback.bpm
        for ((id, sent) in levels.toMap()) p.playback.level(id).let { if (it != sent && send(GuiCommand.SetListLevel(id, it))) levels[id] = it }
    }

    private fun syncLists(p: Parts) {
        for (l in p.cues.lists) {
            val d = encode(p, l)
            if (mine[l.id] == d || !send(GuiCommand.PutCueList(d))) continue
            mine[l.id] = d; lists[l.id] = d
            levels.putIfAbsent(l.id, 1f)
        }
        for (id in lists.keys.toList()) if (p.cues.byId(id) == null && send(GuiCommand.DeleteCueList(id))) { lists -= id; mine -= id; encoded -= id; levels -= id }
    }

    /** Nur neu rechnen, wenn sich die Liste oder ein Preset geändert hat. */
    private fun encode(p: Parts, l: Cuelist): CueListData {
        val now = p.presets.presets.toList()
        if (now !== encodedPresets && now != encodedPresets) encoded.clear()
        encodedPresets = now
        encoded[l.id]?.let { (of, data) -> if (of === l) return data }
        return cueListData(l, p.presets::resolve).also { encoded[l.id] = l to it }
    }

    override fun hold(k: Channel, look: Look) {
        if (!free) return
        val v = valueData(k, look)
        if (held[k] == v || patch.unplaced(v.target.patchId)) return
        if (send(GuiCommand.SetValue(v.target.patchId, k.second, v.value, v.target.cell, true, v.effect, v.source))) held[k] = v
    }

    override fun release(k: Channel) {
        if (!free || k !in held) return
        val t = targetOf(k.first)
        if (send(GuiCommand.ReleaseValue(t.patchId, k.second, t.cell))) held -= k
    }

    override fun play(list: Int, action: PlayAction, cue: Int, fadeMs: Int) {
        val p = parts ?: return
        // eine eben geänderte Liste muss vor dem Go da sein
        sync(p)
        if (free) send(GuiCommand.Play(list, action, cue, fadeMs))
    }

    /** Gruppen, Presets und alles andere, was nur die GUI versteht. */
    fun keep(text: String): Boolean {
        if (!free || !known) return false
        if (!send(GuiCommand.SetConsoleData(text))) return false
        console = text
        return true
    }

    /** Lässt den Master die Show in ihre Datei schreiben. Null, wenn die Bitte raus ist, das Ergebnis kommt als Meldung. */
    fun save(): String? {
        val p = parts ?: return "Noch nicht verbunden"
        if (!canSave) return "Der Master läuft ohne Showdatei, es gibt nichts, wohin er speichern könnte"
        p.shows.save()
        sync(p)
        if (!live || !send(GuiCommand.SaveShow)) return "Keine Verbindung zum Master"
        saving = true
        return null
    }

    /** Fragt nach den Shows des Masters, die Antwort steht danach in [folder]. Ein älterer Master antwortet nicht. Mit [again] bleibt die alte Antwort bis zur neuen stehen. */
    fun askShows(again: Boolean = false) {
        if (!again) folder = null
        val p = parts ?: return
        p.shows.save()
        sync(p)
        if (free) send(GuiCommand.ListShows)
    }

    /** Öffnet eine andere Show oder speichert unter neuem Namen. [done] bekommt null, wenn es geklappt hat, sonst den Grund. */
    fun change(action: ShowAction, name: String, saveFirst: Boolean = false, done: (String?) -> Unit) {
        val p = parts
        if (p == null || !free || !known) return done("Keine Verbindung zum Master")
        p.shows.save()
        sync(p)
        if (send(GuiCommand.ShowRequest(action, name, saveFirst))) changing = done else done("Keine Verbindung zum Master")
    }
}
