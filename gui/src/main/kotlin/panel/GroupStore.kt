package archx.gui.panel

import androidx.compose.runtime.mutableStateListOf

data class FixtureGroup(val name: String, val ids: Set<Int>)

/** Gespeicherte Auswahlen. Nur im Speicher, nach dem Beenden ist alles weg (Show-Datei kommt später). */
class GroupStore {
    val groups = mutableStateListOf<FixtureGroup>()

    private var counter = 0

    fun save(ids: Set<Int>): FixtureGroup {
        counter++
        return FixtureGroup("Gruppe $counter", ids).also { groups += it }
    }

    fun remove(group: FixtureGroup) {
        groups.remove(group)
    }

    /** Fixtures, die es nach einer neuen Show nicht mehr gibt, aus allen Gruppen nehmen. */
    fun retain(valid: Set<Int>) {
        for (i in groups.indices) {
            val g = groups[i]
            if (g.ids.any { it !in valid }) groups[i] = g.copy(ids = g.ids.filterTo(HashSet()) { it in valid })
        }
    }
}
