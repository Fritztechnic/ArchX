package archx.gui.ui

/**
 * Ein Layout ist nur Daten: ein Modul oder eine Teilung in zwei Hälften.
 * Der Pfad zeigt mit 0/1 in die Teilungen, leer ist die Wurzel.
 */
sealed interface Layout {
    data class Leaf(val moduleId: String) : Layout

    data class Split(
        val horizontal: Boolean,
        val first: Layout,
        val second: Layout,
        val fraction: Float = 0.5f,
    ) : Layout
}

data class WorkspaceDef(val name: String, val layout: Layout)

typealias Path = List<Int>

private fun Layout.mapAt(path: Path, f: (Layout) -> Layout?): Layout? {
    if (path.isEmpty()) return f(this)
    val s = this as? Layout.Split ?: return this
    return if (path[0] == 0) {
        val n = s.first.mapAt(path.drop(1), f) ?: return s.second
        s.copy(first = n)
    } else {
        val n = s.second.mapAt(path.drop(1), f) ?: return s.first
        s.copy(second = n)
    }
}

fun Layout.setModule(path: Path, id: String): Layout = mapAt(path) { Layout.Leaf(id) }!!

fun Layout.splitAt(path: Path, horizontal: Boolean, newId: String): Layout =
    mapAt(path) { Layout.Split(horizontal, it, Layout.Leaf(newId)) }!!

fun Layout.setFraction(path: Path, fraction: Float): Layout =
    mapAt(path) { (it as? Layout.Split)?.copy(fraction = fraction) ?: it }!!

/** Wirft das Feld raus, die Schwester rückt nach. Null, wenn die Wurzel selbst weg ist. */
fun Layout.removeAt(path: Path): Layout? = mapAt(path) { null }

fun Layout.moduleIds(): List<String> = when (this) {
    is Layout.Leaf -> listOf(moduleId)
    is Layout.Split -> first.moduleIds() + second.moduleIds()
}

object DefaultWorkspaces {
    fun create() = listOf(
        WorkspaceDef("Fader", Layout.Leaf("faders")),
        WorkspaceDef(
            "Programmer",
            Layout.Split(
                horizontal = true,
                first = Layout.Split(false, Layout.Leaf("fixtures"), Layout.Leaf("groups"), 0.62f),
                second = Layout.Leaf("programmer"),
                fraction = 0.46f,
            ),
        ),
        WorkspaceDef("Playback", Layout.Split(false, Layout.Leaf("executors"), Layout.Leaf("faders"), 0.3f)),
        WorkspaceDef("Tabelle", Layout.Split(true, Layout.Leaf("sheet"), Layout.Leaf("programmer"), 0.62f)),
    )
}
