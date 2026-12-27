package archx.gui.ui

import archx.gui.panel.DemoPatchService
import archx.gui.panel.FaderPanelModel
import archx.gui.panel.FixtureGroup
import archx.gui.panel.GroupStore
import archx.gui.panel.PatchService

/** Lokale Show ohne Master, nur zum Ausprobieren der Oberfläche (`--demo`). */
object DemoShow {
    class Demo(val model: FaderPanelModel, val patch: PatchService)

    /** Ein paar Gruppen, damit Pool und Playback-Leiste nicht leer anfangen. */
    fun groups(model: FaderPanelModel) = GroupStore().apply {
        for ((name, ids) in model.fixtures.groupBy { it.name.substringBeforeLast(' ') }) groups += FixtureGroup(name, ids.mapTo(LinkedHashSet()) { it.patchId }, freeSlot())
        groups += FixtureGroup("Farbe", model.fixtures.filter { f -> f.attributes.any { it.name == "Red" } }.mapTo(LinkedHashSet()) { it.patchId }, freeSlot())
    }

    fun create(onChanged: () -> Unit): Demo {
        val m = FaderPanelModel { _, _, _ -> }
        m.onChanged = onChanged
        val patch = DemoPatchService(m, DemoPatchService.demoEntries())
        m.setConnected(true)
        return Demo(m, patch)
    }
}
