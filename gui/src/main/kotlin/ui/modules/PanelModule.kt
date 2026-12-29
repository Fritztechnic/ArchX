package archx.gui.ui.modules

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import archx.gui.guilink.FixtureView
import archx.gui.panel.ControlHub
import archx.gui.panel.CueStore
import archx.gui.panel.Cuelist
import archx.gui.panel.FaderBank
import archx.gui.panel.FaderPanelModel
import archx.gui.panel.FxEditor
import archx.gui.panel.History
import archx.gui.panel.GroupStore
import archx.gui.panel.MacroStore
import archx.gui.panel.MasterBoard
import archx.gui.panel.MorphPad
import archx.gui.panel.PatchService
import archx.gui.panel.PlaybackEngine
import archx.gui.panel.PresetStore
import archx.gui.panel.Programmer
import archx.gui.panel.SelectionModel
import archx.gui.panel.Spot
import archx.gui.panel.StageStore
import archx.gui.panel.GrandMaster
import archx.gui.panel.Rgb
import archx.gui.panel.isCell
import archx.gui.panel.targetOf
import archx.gui.panel.outputColor
import archx.gui.panel.slot
import archx.gui.ui.ConsoleState
import archx.gui.ui.components.ToastState

/** Alles, was ein Modul braucht. [version] ändert sich bei jeder Änderung im Model, davon abhängig neu einlesen. */
class ModuleContext(
    val model: FaderPanelModel,
    val version: Int,
    val selection: SelectionModel,
    val groups: GroupStore,
    val bank: FaderBank,
    val toasts: ToastState,
    val master: MasterBoard,
    val programmer: Programmer,
    val presets: PresetStore,
    val console: ConsoleState,
    val cues: CueStore,
    val playback: PlaybackEngine,
    val stage: StageStore,
    val macros: MacroStore,
    val morph: MorphPad,
    val control: ControlHub,
    val fx: FxEditor,
    val history: History,
    val patch: PatchService? = null,
) {
    val connected: Boolean = model.connected
    val fixtures: List<FixtureView> = model.fixtures

    /** Liste, auf die Leertaste und Befehle ohne Nummer wirken. */
    val mainList: Cuelist? get() = console.cuelist?.let(cues::byId) ?: cues.lists.minByOrNull { it.slot }

    /** Bühnenplätze aller Fixtures. */
    val spots: Map<Int, Spot> by derivedStateOf { stage.spots(fixtures.groupBy { typeName(it) }.values.map { l -> l.map { it.patchId } }) }

    /** Licht je Fixture. Im Blind-Betrieb das, was der Programmer vorhat. */
    val lights: Map<Int, Rgb> by derivedStateOf {
        fun shown(id: Int, attribute: String) = if (programmer.blind) programmer.level(id, attribute) else values[id to attribute] ?: 0f
        fixtures.mapNotNull { f ->
            // Zellen leuchten nur, soweit der gemeinsame Dimmer offen ist
            val shared = (targetOf(f.patchId).patchId to GrandMaster.DIMMER).takeIf { f.isCell && it in values }?.let { shown(it.first, it.second) } ?: 1f
            outputColor(f.attributes.associate { it.name to shown(f.patchId, it.name) })?.let { f.patchId to if (shared < 1f) Rgb(it.r * shared, it.g * shared, it.b * shared) else it }
        }.toMap()
    }

    fun has(id: Int, attribute: String): Boolean = (id to attribute) in raw

    /** Nummer, die der Nutzer sieht und tippt. */
    fun number(id: Int): Int {
        val t = targetOf(id)
        val number = patch?.meta(t.patchId)?.number ?: t.patchId
        // Zelle 3 von Nr. 12 ist 12003
        return if (t.cell == 0) number else number * 1000 + t.cell
    }

    /** Gerätetyp; ohne Patch-Daten der Name ohne laufende Nummer. */
    fun typeName(f: FixtureView): String =
        patch?.let { p -> p.meta(targetOf(f.patchId).patchId)?.let { m -> p.types.firstOrNull { it.id == m.typeId }?.name } }?.let { if (f.isCell) "$it, Zelle" else it } ?: f.name.trimEnd { it.isDigit() || it == ' ' }.ifEmpty { "Fixture" }

    private val raw: Map<Pair<Int, String>, Float> =
        fixtures.flatMap { f -> f.attributes.map { (f.patchId to it.name) to (model.valueOf(f.patchId, it.name) ?: 0f) } }.toMap()

    /** Was gerade ausgegeben wird, also nach Grand Master und Blackout. Das Model wird einmal pro Version gelesen. */
    val values: Map<Pair<Int, String>, Float> by derivedStateOf {
        fixtures.flatMap { f -> f.attributes.map { a -> (f.patchId to a.name) to master.gm.out(f, a.name, raw.getValue(f.patchId to a.name), programmer.highlighted) } }.toMap()
    }
}

/**
 * Ein Fenster der Oberfläche. Neues Modul = Klasse schreiben und in [Modules.all] eintragen,
 * danach kann es in jedem Workspace-Layout benutzt werden.
 */
interface PanelModule {
    val id: String
    val title: String

    @Composable
    fun Content(ctx: ModuleContext)
}

object Modules {
    val all: List<PanelModule> = listOf(
        FixturesModule,
        FadersModule,
        PresetsModule,
        CuelistsModule,
        CuesModule,
        EffectsModule,
        StageModule,
        IdeasModule,
        MorphModule,
        MacrosModule,
        ControlModule,
        MasterModule,
        ProgrammerModule,
        GroupsModule,
        ExecutorsModule,
        SheetModule,
        PatchModule,
    )

    fun byId(id: String): PanelModule? = all.firstOrNull { it.id == id }
}
