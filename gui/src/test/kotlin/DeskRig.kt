package archx.gui

import archx.gui.guilink.GuiCommand
import archx.gui.panel.ControlHub
import archx.gui.panel.CueStore
import archx.gui.panel.FaderPanelModel
import archx.gui.panel.GrandMaster
import archx.gui.panel.GroupStore
import archx.gui.panel.History
import archx.gui.panel.MacroStore
import archx.gui.panel.MasterDesk
import archx.gui.panel.MorphPad
import archx.gui.panel.PlaybackEngine
import archx.gui.panel.PresetStore
import archx.gui.panel.Programmer
import archx.gui.panel.ShowStore
import archx.gui.panel.StageStore

/** Alles, was die Oberfläche mit dem Master abgleicht, ohne Fenster. */
open class DeskRig(send: (GuiCommand) -> Boolean) {
    val desk = MasterDesk(send)
    val model = FaderPanelModel { _, _, _ -> error("mit Master geht nichts am Desk vorbei") }
    val groups = GroupStore()
    val presets = PresetStore()
    val cues = CueStore()
    val gm = GrandMaster(model, desk) { groups.groups.toList() }
    val prog = Programmer(model, gm, desk)
    val play = PlaybackEngine(cues, prog, presets::resolve, desk)
    val stage = StageStore()
    val macros = MacroStore()
    val morph = MorphPad(prog, presets::resolve)
    val control = ControlHub()
    val shows = ShowStore(null, groups, presets, cues, play, stage, macros, morph, control, desk)
    val history = History(groups, presets, cues, macros, stage, morph, control, prog, gm, { model.fixtures.mapTo(HashSet()) { it.patchId } }).also { shows.onReplaced = it::reset }
    val said = ArrayList<String>()

    init { desk.attach(MasterDesk.Parts(model, prog, gm, groups, cues, presets, play, shows, history) { t, _ -> said += t }) }
}
