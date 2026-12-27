package archx.gui.ui.modules

import archx.gui.ui.components.laneShape
import androidx.compose.foundation.layout.IntrinsicSize
import archx.gui.ui.components.LaneWidth
import archx.gui.ui.components.NameTag
import archx.gui.ui.theme.Edge
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import archx.gui.ui.components.EmptyState
import archx.gui.ui.components.clickWithModifiers
import androidx.compose.foundation.HorizontalScrollbar
import androidx.compose.foundation.defaultScrollbarStyle
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import archx.gui.ui.components.PanelFrame
import archx.gui.ui.components.MenuEntry
import archx.gui.ui.components.RightClickMenu
import androidx.compose.foundation.layout.fillMaxSize
import archx.gui.ui.components.VerticalFader
import archx.gui.ui.theme.Palette

/** Alles um die Bahn herum: Rand 30, Attributname 24, Name 28, Adresse 22. */
private const val ChromeHeight = 104

object FadersModule : PanelModule {
    override val id = "faders"
    override val title = "Fader"

    @Composable
    override fun Content(ctx: ModuleContext) {
        var onlySelected by remember { mutableStateOf(false) }
        val sel = ctx.selection.selected
        val bank = ctx.bank.ids
        val byId = ctx.fixtures.associateBy { it.patchId }
        // leere Fläche = alles zeigen, sonst nur was draufliegt
        val fixtures = when {
            onlySelected -> ctx.fixtures.filter { it.patchId in sel }
            bank.isNotEmpty() -> bank.mapNotNull { byId[it] }
            else -> ctx.fixtures
        }
        val panelMenu = {
            listOf(
                MenuEntry.Item(if (onlySelected) "Alle der Fläche zeigen" else "Nur Auswahl zeigen") { onlySelected = !onlySelected },
                MenuEntry.Item("Auswahl auf die Fläche legen", enabled = sel.isNotEmpty()) { ctx.bank.add(sel) },
                MenuEntry.Divider,
                MenuEntry.Item("Fläche leeren", danger = true, enabled = bank.isNotEmpty()) { ctx.bank.clear() },
            )
        }

        PanelFrame(title, actions = {
            val note = if (onlySelected) "Auswahl" else if (bank.isEmpty()) "alle" else "${bank.size} auf der Fläche"
            Text(note, color = Palette.TextLo, fontSize = 12.sp)
        }) {
          RightClickMenu(Modifier.fillMaxSize(), entries = panelMenu) {
            BoxWithConstraints(Modifier.fillMaxHeight()) {
                val faderHeight = (maxHeight - ChromeHeight.dp).coerceIn(90.dp, 900.dp)
                if (fixtures.isEmpty()) {
                    if (onlySelected) EmptyState("Nichts ausgewählt", "Wähle Fixtures aus oder zeige per Rechtsklick wieder alle.")
                    else EmptyState("Keine Fixtures in der Show", noFixturesHint(ctx))
                }
                val listState = rememberLazyListState()
                LazyRow(
                    Modifier.fillMaxHeight(),
                    state = listState,
                    contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    items(fixtures, key = { it.patchId }) { f ->
                        val on = f.patchId in sel
                        RightClickMenu(entries = {
                            buildList {
                                add(MenuEntry.Title(f.name))
                                add(MenuEntry.Item(if (on) "Aus Auswahl nehmen" else "Auswählen") { ctx.selection.toggle(f.patchId) })
                                if (f.patchId in bank) add(MenuEntry.Item("Von Fläche nehmen") { ctx.bank.remove(listOf(f.patchId)) })
                                else add(MenuEntry.Item("Auf Fläche legen") { ctx.bank.add(listOf(f.patchId)) })
                                add(MenuEntry.Divider)
                                addAll(panelMenu())
                            }
                        }) {
                        // ist das Feld sehr niedrig, scrollt die Karte statt unten abgeschnitten zu werden
                        Column(Modifier.heightIn(max = maxHeight - 30.dp).width(IntrinsicSize.Min).verticalScroll(rememberScrollState())) {
                            Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                // eine einzelne Bahn wird breiter, sonst passt der Name nicht darunter
                                val lane = if (f.attributes.size == 1) 88.dp else LaneWidth
                                f.attributes.forEachIndexed { i, a ->
                                    Column(Modifier.width(lane)) {
                                        VerticalFader(
                                            label = "${f.name} ${a.name}",
                                            value = ctx.values[f.patchId to a.name] ?: 0f,
                                            enabled = ctx.connected,
                                            height = faderHeight,
                                            color = Palette.attribute(a.name),
                                            width = lane,
                                            shape = laneShape(i, f.attributes.size),
                                            onValueChange = { ctx.model.setValueFromUser(f.patchId, a.name, it) },
                                        )
                                        Box(Modifier.height(24.dp).fillMaxWidth(), contentAlignment = Alignment.Center) {
                                            Text(a.name, color = Palette.TextMid, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                }
                            }
                            Column(
                                Modifier.fillMaxWidth()
                                    .semantics { role = Role.Button; selected = on; contentDescription = "${f.name} auswählen" }
                                    .clickWithModifiers { ctrl, shift -> ctx.selection.click(f.patchId, fixtures.map { it.patchId }, ctrl, shift) },
                            ) {
                                NameTag(f.name, on, Modifier.fillMaxWidth())
                                Text(
                                    "${f.universe}.${f.address.toString().padStart(3, '0')}",
                                    color = Palette.TextLo, fontSize = 12.sp, maxLines = 1,
                                    modifier = Modifier.height(22.dp).padding(start = 8.dp, top = 2.dp),
                                )
                            }
                        }
                        }
                    }
                }
                HorizontalScrollbar(
                    rememberScrollbarAdapter(listState),
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 14.dp, vertical = 3.dp).height(6.dp),
                    style = defaultScrollbarStyle().copy(
                        unhoverColor = Palette.Line, hoverColor = Palette.LineStrong, thickness = 6.dp,
                        shape = Edge,
                    ),
                )
            }
          }
        }
    }
}
