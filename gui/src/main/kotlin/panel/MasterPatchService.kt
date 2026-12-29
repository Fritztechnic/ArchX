package archx.gui.panel

import archx.gui.guilink.AttributeView
import archx.gui.guilink.FixtureView
import archx.gui.guilink.PatchData
import archx.gui.guilink.PatchView

/** Patch, den der Master hält. Jede Änderung geht als ganzer Patch an [send], es gilt, was er antwortet. */
class MasterPatchService(private val send: (List<PatchData>) -> Boolean) : PatchEditor(emptyList(), emptyList()) {
    override var types: List<FixtureType> = emptyList()
        private set

    // Typ und Mode sind beim Master zusammen eine Nummer
    private val typeIds = HashMap<Pair<String, String>, Int>()
    private var nextId = 1
    private var open = 0

    override fun freeId() = nextId

    override fun publish() {
        if (send(entries.map(::dataOf))) open++
        nextId = maxOf(nextId, (entries.maxOfOrNull { it.id } ?: 0) + 1)
    }

    private fun dataOf(e: PatchEntry) = PatchData(
        e.id, e.meta.number, e.name, typeIds[e.meta.typeId to e.meta.mode] ?: 0, e.universe, e.address, e.meta.virtualDimmer, e.meta.invertPan, e.meta.invertTilt,
    )

    /** Neue Verbindung: Antworten auf alte Änderungen kommen nicht mehr. */
    fun reset(view: PatchView) { open = 0; if (dataOf(view) != entries) history.clear(); take(view) }

    /** Antwort des Masters. Ist noch eine jüngere Änderung unterwegs, gilt erst deren Antwort. */
    fun answered(view: PatchView, error: Boolean) {
        open = maxOf(0, open - 1)
        if (error) history.removeLastOrNull()
        if (open == 0) take(view)
    }

    private fun take(view: PatchView) {
        nextId = maxOf(nextId, view.nextId)
        typeIds.clear()
        types = view.types.groupBy { it.manufacturer to it.name }.map { (key, modes) ->
            val id = "${key.first}\n${key.second}"
            val names = HashSet<String>()
            FixtureType(id, key.first, key.second, modes.map { m ->
                val plain = m.mode.ifBlank { "Standard" }
                val name = generateSequence(1) { it + 1 }.map { if (it == 1) plain else "$plain ($it)" }.first { names.add(it) }
                typeIds[id to name] = m.id
                FixtureMode(name, m.attributes, m.channelCount)
            })
        }
        entries = dataOf(view)
    }

    private fun dataOf(view: PatchView): List<PatchEntry> {
        val modes = typeIds.entries.associate { it.value to it.key }
        val used = HashSet<Int>()
        val wanted = view.patch.mapTo(HashSet()) { it.number }
        return view.patch.map { p ->
            // ältere Shows kennen keine Nummern
            val number = if (p.number > 0 && used.add(p.number)) p.number else generateSequence(1) { it + 1 }.first { it !in wanted && used.add(it) }
            val (type, mode) = modes[p.typeId] ?: ("" to "")
            PatchEntry(p.id, p.name, p.universe, p.address, PatchMeta(number, type, mode, p.invertPan, p.invertTilt, p.virtualDimmer))
        }
    }

    /** Ohne Adresse nimmt der Master keine Werte an. */
    fun unplaced(id: Int): Boolean = entries.any { it.id == id && (it.universe <= 0 || it.address <= 0) }

    /** [shown] in der Reihenfolge des Patches, ergänzt um Fixtures ohne Adresse, die der Master nicht zeigt. */
    fun complete(shown: List<FixtureView>): List<FixtureView> {
        val byId = shown.associateBy { it.patchId }
        val listed = entries.map { e -> byId[e.id] ?: FixtureView(e.id, e.name, 0, 0, attrs(e).map { AttributeView(it, 0f) }, channelCount = type(e)?.mode(e.meta.mode)?.channels ?: 0) }
        return listed + shown.filter { f -> entries.none { it.id == f.patchId } }
    }
}
