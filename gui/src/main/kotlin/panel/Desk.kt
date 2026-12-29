package archx.gui.panel

import archx.gui.guilink.FixtureView
import archx.gui.guilink.PlayAction
import archx.gui.guilink.Target

/**
 * Der Master, von der Oberfläche aus gesehen: er rechnet Blenden, Effekte und Grand Master, die GUI sagt nur, was gilt.
 * Programmer, [GrandMaster] und [PlaybackEngine] rechnen ohne Desk selbst (Demo).
 */
interface Desk {
    /** Hält einen Wert über allen Cuelisten fest, bis zum [release]. */
    fun hold(k: Channel, look: Look)

    fun release(k: Channel)

    /** Grand Master, Gruppen, Highlight, Tempo oder ein Listenpegel haben sich geändert. */
    fun touch()

    /** [cue] ist eine Nummer in Tausendsteln. */
    fun play(list: Int, action: PlayAction, cue: Int = 0, fadeMs: Int = 0)
}

// Zellen von Pixel-Fixtures sind in der Oberfläche eigene Fixtures. Ihre Id enthält die des Geräts.
private const val CELL_SHIFT = 20

fun cellId(patchId: Int, cell: Int): Int = (cell shl CELL_SHIFT) or patchId

/** Zu welchem Gerät und zu welcher Zelle die Id gehört, Zelle 0 ist das Gerät selbst. */
fun targetOf(id: Int) = Target(id and ((1 shl CELL_SHIFT) - 1), id ushr CELL_SHIFT)

val FixtureView.isCell: Boolean get() = targetOf(patchId).cell > 0

/** Hängt hinter jedes Gerät seine Zellen als eigene Fixtures ohne DMX-Adresse. */
fun withCells(fixtures: List<FixtureView>): List<FixtureView> = fixtures.flatMap { f ->
    listOf(f) + f.cells.map { c -> FixtureView(cellId(f.patchId, c.index), "${f.name}, ${c.name.ifBlank { "Zelle ${c.index}" }}", 0, 0, c.attributes) }
}
