package archx.gui.ui

/**
 * Ein Layout ist nur Daten: ein Modul oder eine Teilung in zwei Hälften.
 * Neue Workspaces = neuen Eintrag in [DefaultWorkspaces], mehr braucht es nicht.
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

object DefaultWorkspaces {
    val all = listOf(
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
        WorkspaceDef(
            "Playback",
            Layout.Split(false, Layout.Leaf("executors"), Layout.Leaf("faders"), 0.3f),
        ),
        WorkspaceDef(
            "Tabelle",
            Layout.Split(true, Layout.Leaf("sheet"), Layout.Leaf("programmer"), 0.62f),
        ),
    )
}
