package archx.gui.ui.modules

import androidx.compose.runtime.Composable
import archx.gui.guilink.FixtureView
import archx.gui.panel.CueStore
import archx.gui.panel.Cuelist
import archx.gui.panel.FaderBank
import archx.gui.panel.FaderPanelModel
import archx.gui.panel.GroupStore
import archx.gui.panel.MasterBoard
import archx.gui.panel.PatchService
import archx.gui.panel.PlaybackEngine
import archx.gui.panel.PresetStore
import archx.gui.panel.Programmer
import archx.gui.panel.SelectionModel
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
    val patch: PatchService? = null,
) {
    val connected: Boolean = model.connected
    val fixtures: List<FixtureView> = model.fixtures

    /** Liste, auf die Leertaste und Befehle ohne Nummer wirken. */
    val mainList: Cuelist? get() = console.cuelist?.let(cues::byId) ?: cues.lists.minByOrNull { it.slot }

    fun has(id: Int, attribute: String): Boolean = (id to attribute) in values

    /** Nummer, die der Nutzer sieht und tippt. */
    fun number(id: Int): Int = patch?.meta(id)?.number ?: id

    /** Gerätetyp; ohne Patch-Daten der Name ohne laufende Nummer. */
    fun typeName(f: FixtureView): String =
        patch?.let { p -> p.meta(f.patchId)?.let { m -> p.types.firstOrNull { it.id == m.typeId }?.name } } ?: f.name.trimEnd { it.isDigit() || it == ' ' }.ifEmpty { "Fixture" }

    /** Was gerade ausgegeben wird, also nach Grand Master und Blackout, einmal pro Version gelesen. */
    val values: Map<Pair<Int, String>, Float> =
        fixtures.flatMap { f -> f.attributes.map { (f.patchId to it.name) to (model.valueOf(f.patchId, it.name) ?: 0f) } }.toMap()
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
        MasterModule,
        ProgrammerModule,
        GroupsModule,
        ExecutorsModule,
        SheetModule,
        PatchModule,
    )

    fun byId(id: String): PanelModule? = all.firstOrNull { it.id == id }
}
