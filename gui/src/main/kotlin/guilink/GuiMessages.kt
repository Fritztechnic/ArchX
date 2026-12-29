package archx.gui.guilink

// Hilfe (fertig): Datenklassen der GUI-Seite, unabhängig vom generierten Protobuf-Code.
// Der Rest der GUI (FaderPanelModel, UI) kennt nur diese Typen. Was die Felder bedeuten, steht in schema/gui_link.proto.

data class AttributeView(val name: String, val value: Float)

/** Eine einzeln steuerbare Zelle eines Pixel-Fixtures. */
data class CellView(val index: Int, val name: String, val attributes: List<AttributeView>)

/** [channelCount]: belegte DMX-Kanäle, 0 = unbekannt. */
data class FixtureView(
    val patchId: Int,
    val name: String,
    val universe: Int,
    val address: Int,
    val attributes: List<AttributeView>,
    val cells: List<CellView> = emptyList(),
    val channelCount: Int = 0,
)

/** Ein ganzes Fixture ([cell] 0) oder eine seiner Zellen. */
data class Target(val patchId: Int, val cell: Int = 0)

/** Bewegung um einen Wert, [wave] ist die Nummer der Form. */
data class EffectData(val wave: Int, val size: Float, val beats: Float, val phase: Float)

/** Ein Wert im Programmer oder in einem Cue. [source] ist das Preset, aus dem er stammt. */
data class ValueData(val target: Target, val attribute: String, val value: Float, val effect: EffectData? = null, val source: String = "")

data class GroupMasterData(val name: String, val level: Float, val flash: Boolean, val targets: List<Target>)

/** [number] in Tausendsteln, 1500 = Cue 1.5. [followMs] null = wartet auf Go. */
data class CueData(val id: Int, val number: Int, val name: String, val fadeMs: Int, val delayMs: Int, val followMs: Int?, val values: List<ValueData>)

data class CueListData(val id: Int, val name: String, val slot: Int, val color: Int, val loop: Boolean, val cues: List<CueData>)

/** Ein Fixture im Patch, auch ohne DMX-Adresse (dann sind [universe] und [address] 0). */
data class PatchData(
    val id: Int, val number: Int, val name: String, val typeId: Int, val universe: Int, val address: Int,
    val virtualDimmer: Boolean = false, val invertPan: Boolean = false, val invertTilt: Boolean = false,
)

data class FixtureTypeView(val id: Int, val manufacturer: String, val name: String, val mode: String, val channelCount: Int, val attributes: List<String>)

/** Der ganze Patch und was sich patchen lässt. [nextId] ist die erste freie Id. */
data class PatchView(val patch: List<PatchData>, val types: List<FixtureTypeView>, val nextId: Int)

enum class OutputProtocol { ART_NET, SACN }

/** Wohin die DMX-Ausgabe sendet. [target] leer = sACN-Multicast, dann ist [card] die Adresse der Netzwerkkarte oder leer (das System wählt). */
data class OutputSettings(val protocol: OutputProtocol, val target: String, val card: String = "", val priority: Int = 100)

/** An [broadcast] Geschicktes erreicht alle Geräte im Netz dieser Karte. */
data class NetworkCard(val name: String, val address: String, val broadcast: String)

enum class PlayAction { GO, BACK, GOTO, RELEASE, PAUSE, RESUME }

/** Was der Master der GUI schickt. */
sealed interface MasterEvent {
    /** Alle Fixtures mit Werten: nach dem Verbinden und nach jeder Änderung am Patch. */
    data class ShowView(val fixtures: List<FixtureView>) : MasterEvent

    /** Ein einzelner Wert hat sich geändert, vor Grand Master und Gruppen. */
    data class ValueChanged(val patchId: Int, val attribute: String, val value: Float, val cell: Int = 0) : MasterEvent

    data class MasterState(val level: Float, val blackout: Boolean, val groups: List<GroupMasterData>, val bpm: Int) : MasterEvent

    /** Alles, um dort weiterzumachen, wo die GUI aufgehört hat. [consoleData] leer = noch nie gesichert. */
    data class Session(
        val showName: String, val canSave: Boolean, val consoleData: String, val cueLists: List<CueListData>, val programmer: List<ValueData>, val patch: PatchView,
    ) : MasterEvent

    /** Stand einer Cueliste. [current] ist die Nummer des laufenden Cues, 0 = keiner. */
    data class PlaybackState(
        val list: Int, val current: Int, val elapsedMs: Int, val delayMs: Int, val fadeMs: Int, val paused: Boolean, val releasing: Boolean, val level: Float,
    ) : MasterEvent

    /** [error] leer = gespeichert. */
    data class ShowSaved(val error: String) : MasterEvent

    /** Shows im Ordner des Masters. [current] leer = die laufende liegt nicht dort, [available] false = er kennt keinen Ordner. */
    data class ShowList(val available: Boolean, val names: List<String>, val current: String, val unsaved: Boolean) : MasterEvent

    /** Antwort auf [GuiCommand.ShowRequest]. [error] leer = gelungen, [name] ist jetzt offen. */
    data class ShowOpened(val action: ShowAction, val name: String, val error: String) : MasterEvent

    /** Gerätetypen zusätzlich zu denen aus [PatchView]. */
    data class FixtureLibrary(val types: List<FixtureTypeView>) : MasterEvent

    /** Stand der DMX-Ausgabe. [settings] null = unbekannt, [error] leer = die letzte Änderung hat geklappt, [failing] = das Netzwerk nimmt nichts an. */
    data class OutputState(val connected: Boolean, val settings: OutputSettings?, val error: String, val failing: Boolean, val cards: List<NetworkCard>) : MasterEvent

    /** Antwort auf [GuiCommand.SetPatch]. [error] leer = übernommen, [patch] gilt jetzt in jedem Fall. */
    data class PatchResult(val error: String, val patch: PatchView) : MasterEvent
}

/** Bei [SAVE_AS] läuft die Show unter neuem Namen weiter, die anderen beiden ersetzen sie. */
enum class ShowAction { OPEN, NEW, SAVE_AS }

/** Was die GUI dem Master schickt. */
sealed interface GuiCommand {
    /** [override]: gilt vor allen Cuelisten (Programmer). */
    data class SetValue(
        val patchId: Int, val attribute: String, val value: Float,
        val cell: Int = 0, val override: Boolean = false, val effect: EffectData? = null, val source: String = "",
    ) : GuiCommand

    data class ReleaseValue(val patchId: Int, val attribute: String, val cell: Int = 0) : GuiCommand
    data class SetMaster(val level: Float, val blackout: Boolean) : GuiCommand
    data class SetGroupMasters(val groups: List<GroupMasterData>) : GuiCommand
    data class Highlight(val targets: List<Target>) : GuiCommand
    data class SetTempo(val bpm: Int) : GuiCommand
    data class Play(val list: Int, val action: PlayAction, val cue: Int = 0, val fadeMs: Int = 0) : GuiCommand
    data class SetListLevel(val list: Int, val level: Float) : GuiCommand
    data class PutCueList(val list: CueListData) : GuiCommand
    data class DeleteCueList(val list: Int) : GuiCommand
    data class SetConsoleData(val text: String) : GuiCommand
    data class SetPatch(val patch: List<PatchData>) : GuiCommand
    data class SetOutput(val settings: OutputSettings) : GuiCommand
    data object SaveShow : GuiCommand
    data object ListShows : GuiCommand
    data class ShowRequest(val action: ShowAction, val name: String, val saveFirst: Boolean = false) : GuiCommand
}

/** Rückmeldungen des [GuiLinkClient]. Alle Aufrufe kommen aus dem Netzwerk-Thread, NICHT aus dem UI-Thread. */
interface GuiLinkListener {
    fun onConnected() {}
    fun onDisconnected() {}
    fun onEvent(event: MasterEvent) {}
}
