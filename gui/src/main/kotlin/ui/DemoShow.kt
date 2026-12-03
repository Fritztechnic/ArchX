package archx.gui.ui

import archx.gui.guilink.AttributeView
import archx.gui.guilink.FixtureView
import archx.gui.panel.FaderPanelModel

/** Lokale Show ohne Master, nur zum Ausprobieren der Oberfläche (`--demo`). */
object DemoShow {
    fun create(onChanged: () -> Unit): FaderPanelModel {
        val m = FaderPanelModel { _, _, _ -> }
        m.onChanged = onChanged
        m.applyShowView(fixtures())
        m.setConnected(true)
        return m
    }

    private fun attrs(vararg names: String) = names.map { AttributeView(it, 0f) }

    private fun fixtures(): List<FixtureView> {
        val out = ArrayList<FixtureView>()
        var id = 1
        var addr = 1
        fun add(name: String, ch: Int, vararg a: String) {
            out += FixtureView(id++, name, 1, addr, attrs(*a))
            addr += ch
        }
        repeat(4) { add("Dimmer ${it + 1}", 1, "Dimmer") }
        repeat(4) { add("LED Par ${it + 1}", 4, "Dimmer", "Red", "Green", "Blue") }
        repeat(2) { add("Wash ${it + 1}", 5, "Dimmer", "Red", "Green", "Blue", "White") }
        repeat(2) { add("Spot ${it + 1}", 6, "Dimmer", "Pan", "Tilt", "Color Wheel", "Gobo", "Zoom") }
        return out
    }
}
