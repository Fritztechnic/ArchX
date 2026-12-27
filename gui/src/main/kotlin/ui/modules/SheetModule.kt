package archx.gui.ui.modules

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.HorizontalScrollbar
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.defaultScrollbarStyle
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import archx.gui.guilink.FixtureView
import archx.gui.ui.components.EmptyState
import archx.gui.ui.components.Glyph
import archx.gui.ui.components.Icon
import archx.gui.ui.components.PanelFrame
import archx.gui.ui.components.RightClickMenu
import archx.gui.ui.components.SearchField
import archx.gui.ui.components.clickWithModifiers
import archx.gui.ui.components.hoverFill
import archx.gui.ui.theme.ControlShape
import archx.gui.ui.theme.Palette
import kotlin.math.roundToInt

/** Tabelle aller Fixtures mit Werten in Prozent. Klick wählt aus, Klick auf die Kopfzeile sortiert. */
object SheetModule : PanelModule {
    override val id = "sheet"
    override val title = "Tabelle"

    private const val Id = "#id"
    private const val Name = "#name"
    private const val Adr = "#adr"

    @OptIn(ExperimentalFoundationApi::class)
    @Composable
    override fun Content(ctx: ModuleContext) {
        var query by remember { mutableStateOf("") }
        var sortKey by remember { mutableStateOf(Id) }
        var asc by remember { mutableStateOf(true) }

        val cols = remember(ctx.fixtures) {
            LinkedHashSet<String>().also { set -> ctx.fixtures.forEach { f -> f.attributes.forEach { set += it.name } } }.toList()
        }
        val q = query.trim()
        val rows = remember(ctx.fixtures, ctx.values, q, sortKey, asc) {
            val filtered = if (q.isEmpty()) ctx.fixtures else ctx.fixtures.filter { it.name.contains(q, true) || it.patchId.toString() == q }
            val cmp: Comparator<archx.gui.guilink.FixtureView> = when (sortKey) {
                Id -> compareBy { it.patchId }
                Name -> compareBy(String.CASE_INSENSITIVE_ORDER) { it.name }
                Adr -> compareBy({ it.universe }, { it.address })
                else -> compareBy { ctx.values[it.patchId to sortKey] ?: -1f }
            }
            filtered.sortedWith(if (asc) cmp else cmp.reversed())
        }
        val order = rows.map { it.patchId }
        val sel = ctx.selection.selected
        val listState = rememberLazyListState()
        val hScroll = rememberScrollState()
        val totalWidth = 56.dp + 180.dp + 84.dp + 76.dp * cols.size

        fun sortBy(k: String) { if (sortKey == k) asc = !asc else { sortKey = k; asc = true } }

        PanelFrame(title, subtitle = "${rows.size} von ${ctx.fixtures.size} Fixtures", actions = { SearchField(query, { query = it }, Modifier.width(200.dp), "Filtern") }) {
            RightClickMenu(Modifier.fillMaxSize(), entries = { selectionEntries(ctx, order) }) { Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    Box(Modifier.fillMaxSize().horizontalScroll(hScroll)) {
                        LazyColumn(Modifier.width(totalWidth).fillMaxHeight(), state = listState) {
                            stickyHeader {
                                Row(Modifier.fillMaxWidth().height(30.dp).background(Palette.Popup), verticalAlignment = Alignment.CenterVertically) {
                                    Head("ID", 56.dp, Id, sortKey, asc, false, ::sortBy)
                                    Head("Name", 180.dp, Name, sortKey, asc, false, ::sortBy)
                                    Head("Adresse", 84.dp, Adr, sortKey, asc, false, ::sortBy)
                                    cols.forEach { Head(it, 76.dp, it, sortKey, asc, true, ::sortBy) }
                                }
                            }
                            items(rows, key = { it.patchId }) { f ->
                                val on = f.patchId in sel
                                val base = if (on) Palette.Raised else Color.Transparent
                                val hover = if (on) Palette.Raised else Palette.Inset
                                Row(
                                    Modifier
                                        .height(30.dp).fillMaxWidth().drawBehind { drawLine(Palette.Line, Offset(0f, size.height), Offset(size.width, size.height)) }
                                        .hoverFill(base, hover)
                                        .semantics { role = Role.Button; selected = on }
                                        .clickWithModifiers { ctrl, shift -> ctx.selection.click(f.patchId, order, ctrl, shift) },
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Cell("${f.patchId}", 56.dp, on, dim = true)
                                    Cell(f.name, 180.dp, on, bold = true)
                                    Cell("${f.universe}.${f.address.toString().padStart(3, '0')}", 84.dp, on, dim = true)
                                    cols.forEach { c ->
                                        val v = ctx.values[f.patchId to c]
                                        ValueCell(v, 76.dp, Palette.attribute(c))
                                    }
                                }
                            }
                        }
                    }
                    VerticalScrollbar(
                        rememberScrollbarAdapter(listState),
                        Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(vertical = 34.dp, horizontal = 2.dp),
                        style = defaultScrollbarStyle().copy(unhoverColor = Palette.Line, hoverColor = Palette.LineStrong, thickness = 6.dp, shape = ControlShape),
                    )
                    if (rows.isEmpty()) {
                        EmptyState(if (ctx.fixtures.isEmpty()) "Keine Fixtures in der Show" else "Nichts gefunden", if (ctx.fixtures.isEmpty()) noFixturesHint(ctx) else "Gefiltert wird nach Name oder ID.", Glyph.Table)
                    }
                }
                HorizontalScrollbar(
                    rememberScrollbarAdapter(hScroll),
                    Modifier.fillMaxWidth().padding(horizontal = 4.dp).height(8.dp),
                    style = defaultScrollbarStyle().copy(unhoverColor = Palette.Line, hoverColor = Palette.LineStrong, thickness = 6.dp, shape = ControlShape),
                )
            } }
        }
    }

    @Composable
    private fun Head(label: String, width: Dp, key: String, sortKey: String, asc: Boolean, right: Boolean, onSort: (String) -> Unit) {
        val active = key == sortKey
        Row(
            Modifier.width(width).fillMaxHeight().hoverFill(Color.Transparent, Palette.Hover).clickable { onSort(key) }.padding(start = if (key == Id) 20.dp else 8.dp, end = 8.dp),
            horizontalArrangement = if (right) Arrangement.End else Arrangement.Start,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                label, color = if (active) Palette.TextHi else Palette.TextLo, fontSize = 13.sp,
                fontWeight = FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (active) Icon(if (asc) Glyph.ArrowUp else Glyph.ArrowDown, Palette.Brand, Modifier.padding(start = 5.dp), 10.dp)
        }
    }

    @Composable
    private fun ValueCell(v: Float?, width: Dp, color: Color) {
        Box(Modifier.width(width).fillMaxHeight().padding(horizontal = 2.dp, vertical = 5.dp), contentAlignment = Alignment.CenterEnd) {
            if (v == null) return@Box
            // feiner Balken unter der Zahl, damit Zahlen immer auf ruhigem Grund stehen
            Box(Modifier.align(Alignment.BottomStart).padding(horizontal = 6.dp).fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)).background(Palette.Strip)) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(v.coerceIn(0f, 1f)).background(color))
            }
            Text("${(v * 100).roundToInt()}", color = if (v > 0f) Palette.TextHi else Palette.TextLo, fontSize = 13.sp, lineHeight = 14.sp, modifier = Modifier.padding(end = 6.dp, bottom = 5.dp))
        }
    }

    @Composable
    private fun Cell(text: String, width: Dp, on: Boolean, dim: Boolean = false, bold: Boolean = false) {
        Text(
            text,
            color = if (dim && !on) Palette.TextMid else Palette.TextHi,
            fontSize = 13.sp,
            fontWeight = if (bold) FontWeight.Medium else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Start,
            modifier = Modifier.width(width).padding(start = if (width == 56.dp) 20.dp else 8.dp, end = 8.dp),
        )
    }
}
