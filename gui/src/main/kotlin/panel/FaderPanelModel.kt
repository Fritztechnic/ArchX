package archx.gui.panel

import archx.gui.guilink.AttributeView
import archx.gui.guilink.FixtureView

/**
 * Zustand der Regler-Oberfläche, ohne Compose (dadurch ohne Fenster testbar).
 *
 * Regeln (jede wird von FaderPanelModelTest geprüft):
 *  - Werte liegen immer in 0.0..1.0 (außerhalb wird begrenzt; NaN/Unendlich vom Nutzer wird ignoriert).
 *  - [setValueFromUser] ruft [sendValue] genau einmal auf, aber nur wenn sich der Wert wirklich ändert,
 *    und nur für bekannte Fixtures/Attribute.
 *  - [onRemoteValueChanged] (Master -> GUI) ändert den Wert, ruft aber NIE [sendValue] auf
 *    (sonst Endlosschleife Master <-> GUI). Unbekannte Fixtures/Attribute werden ignoriert.
 *  - [applyShowView] ersetzt den kompletten Stand. Doppelte patchId: der erste Eintrag gilt;
 *    doppelte Attributnamen in einem Fixture: der erste gilt. Reihenfolge bleibt erhalten.
 *  - [onChanged] wird nach jeder echten Änderung aufgerufen (Show, Wert, Verbindungsstatus), nicht
 *    bei ignorierten Aufrufen und nicht bei unverändertem Wert.
 *  - Thread-sicher: Aufrufe kommen aus dem Netzwerk-Thread (Master-Events) und dem UI-Thread.
 *    [onChanged] wird NICHT unter einem Lock aufgerufen.
 *
 * @param sendValue geht später an GuiLinkClient.sendCommand.
 */
class FaderPanelModel(
    private val sendValue: (patchId: Int, attribute: String, value: Float) -> Unit,
) {
    /** Die UI hängt hier an: z. B. `version++` auf einem Compose-State. Darf aus jedem Thread kommen. */
    @Volatile var onChanged: () -> Unit = {}

    private val lock = Any()
    private var shown: List<FixtureView> = emptyList()
    private val values = HashMap<Pair<Int, String>, Float>()
    private var isConnected = false

    /** Aktuelle Fixtures in Anzeigereihenfolge (Kopie). Werte über [valueOf] lesen. */
    val fixtures: List<FixtureView> get() = synchronized(lock) { shown }

    /** true, solange die Verbindung zum Master steht. */
    val connected: Boolean get() = synchronized(lock) { isConnected }

    fun valueOf(patchId: Int, attribute: String): Float? = synchronized(lock) { values[patchId to attribute] }

    fun applyShowView(view: List<FixtureView>) {
        val seen = HashSet<Int>()
        val next = ArrayList<FixtureView>()
        val nextValues = HashMap<Pair<Int, String>, Float>()
        for (f in view) {
            if (!seen.add(f.patchId)) continue
            val names = HashSet<String>()
            val attrs = f.attributes.filter { names.add(it.name) }.map { AttributeView(it.name, clamp(it.value)) }
            attrs.forEach { nextValues[f.patchId to it.name] = it.value }
            next += f.copy(attributes = attrs)
        }
        synchronized(lock) {
            shown = next
            values.clear()
            values.putAll(nextValues)
        }
        onChanged()
    }

    fun setValueFromUser(patchId: Int, attribute: String, value: Float) {
        if (!value.isFinite()) return
        val v = clamp(value)
        if (!store(patchId, attribute, v)) return
        sendValue(patchId, attribute, v)
        onChanged()
    }

    fun onRemoteValueChanged(patchId: Int, attribute: String, value: Float) {
        if (!value.isFinite()) return
        if (store(patchId, attribute, clamp(value))) onChanged()
    }

    fun setConnected(connected: Boolean) {
        val changed = synchronized(lock) {
            (isConnected != connected).also { isConnected = connected }
        }
        if (changed) onChanged()
    }

    private fun store(patchId: Int, attribute: String, v: Float): Boolean = synchronized(lock) {
        val key = patchId to attribute
        val old = values[key] ?: return false
        if (old == v) return false
        values[key] = v
        true
    }

    private fun clamp(v: Float) = if (v.isNaN()) 0f else v.coerceIn(0f, 1f)
}
