package archx.gui.ui.modules

import androidx.compose.foundation.layout.size
import androidx.compose.ui.semantics.selected
import archx.gui.ui.components.MenuEntry

fun putOnFaders(ctx: ModuleContext) {
    val sel = ctx.selection.selected
    ctx.bank.add(sel)
    ctx.toasts.show("${sel.size} auf der Fader-Fläche")
}

fun saveAsGroup(ctx: ModuleContext) {
    val g = ctx.groups.save(ctx.selection.selected)
    ctx.toasts.show("${g.name} gespeichert (${g.ids.size})")
}

/** Das Rechtsklick-Menü für eine Fixture-Auswahl, überall gleich. [order] ist die sichtbare Reihenfolge. */
fun selectionEntries(ctx: ModuleContext, order: List<Int>): List<MenuEntry> {
    val sel = ctx.selection.selected
    val onBank = sel.filter { it in ctx.bank.ids }
    return buildList {
        add(MenuEntry.Title(if (sel.isEmpty()) "Keine Auswahl" else "${sel.size} gewählt"))
        add(MenuEntry.Item("Auf Fader legen", enabled = sel.isNotEmpty()) { putOnFaders(ctx) })
        if (onBank.isNotEmpty()) add(MenuEntry.Item("Von den Fadern nehmen") { ctx.bank.remove(onBank) })
        add(MenuEntry.Item("Als Gruppe speichern", enabled = sel.isNotEmpty()) { saveAsGroup(ctx) })
        add(MenuEntry.Divider)
        add(MenuEntry.Item("Alle auswählen", enabled = order.isNotEmpty()) { ctx.selection.replace(order) })
        add(MenuEntry.Item("Auswahl umkehren", enabled = order.isNotEmpty()) { ctx.selection.replace(order.filter { it !in sel }) })
        add(MenuEntry.Item("Auswahl aufheben", enabled = sel.isNotEmpty()) { ctx.selection.clear() })
    }
}

/** Patchen geht nur mit PatchService, mit echtem Master kommt der Patch von dort. */
fun noFixturesHint(ctx: ModuleContext): String =
    if (ctx.patch != null) "Lege in der Ansicht „Patch“ welche an." else "Der Master hat noch keine geschickt."
