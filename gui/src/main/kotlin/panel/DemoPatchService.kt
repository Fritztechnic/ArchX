package archx.gui.panel

import archx.gui.guilink.AttributeView
import archx.gui.guilink.FixtureView

/** Kleine Bibliothek für die Demo. */
object DemoLibrary {
    val types: List<FixtureType> = listOf(
        FixtureType("dimmer", "Generic", "Dimmer", listOf(FixtureMode("1ch", listOf("Dimmer")))),
        FixtureType(
            "par", "Generic", "RGB Par",
            listOf(
                FixtureMode("4ch", listOf("Dimmer", "Red", "Green", "Blue")),
                FixtureMode("7ch", listOf("Dimmer", "Red", "Green", "Blue", "Strobe", "Macro", "Speed")),
            ),
        ),
        FixtureType("wash", "Generic", "Wash RGBW", listOf(FixtureMode("5ch", listOf("Dimmer", "Red", "Green", "Blue", "White")))),
        FixtureType(
            "spot", "Generic", "Spot",
            listOf(
                FixtureMode("6ch", listOf("Dimmer", "Pan", "Tilt", "Color Wheel", "Gobo", "Zoom")),
                FixtureMode(
                    "16ch",
                    listOf(
                        "Dimmer", "Pan", "Pan Fine", "Tilt", "Tilt Fine", "Color Wheel", "Gobo", "Gobo Rotation",
                        "Prism", "Focus", "Zoom", "Shutter", "Speed", "Control", "Reset", "Lamp",
                    ),
                ),
            ),
        ),
    )
}

/** Patch nur im Speicher. Jede Änderung geht über [model], die Werte der Attribute bleiben erhalten. */
class DemoPatchService(
    private val model: FaderPanelModel,
    initial: List<PatchEntry>,
    types: List<FixtureType> = DemoLibrary.types,
) : PatchEditor(initial, types) {
    init { publish() }

    override fun publish() {
        model.applyShowView(
            entries.map { e ->
                FixtureView(e.id, e.name, e.universe, e.address, attrs(e).map { AttributeView(it, model.valueOf(e.id, it) ?: 0f) })
            },
        )
    }

    companion object {
        /** Start-Show der Demo. */
        fun demoEntries(): List<PatchEntry> {
            val out = ArrayList<PatchEntry>()
            var id = 1
            var addr = 1
            fun add(name: String, typeId: String, mode: String, ch: Int) {
                out += PatchEntry(id, name, 1, addr, PatchMeta(id, typeId, mode))
                id++
                addr += ch
            }
            repeat(4) { add("Dimmer ${it + 1}", "dimmer", "1ch", 1) }
            repeat(4) { add("LED Par ${it + 1}", "par", "4ch", 4) }
            repeat(2) { add("Wash ${it + 1}", "wash", "5ch", 5) }
            repeat(2) { add("Spot ${it + 1}", "spot", "6ch", 6) }
            return out
        }
    }
}
