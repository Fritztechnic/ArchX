package archx.gui.ui.modules

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import archx.gui.panel.channels
import archx.gui.panel.lastAddress
import archx.gui.panel.patchConflicts
import archx.gui.ui.components.MenuEntry
import archx.gui.ui.components.PanelFrame
import archx.gui.ui.components.RightClickMenu
import archx.gui.ui.components.SearchField
import archx.gui.ui.components.clickWithModifiers
import archx.gui.ui.components.hoverFill
import archx.gui.ui.theme.Palette

/** Patch-Liste: wo liegt welches Fixture im DMX, Überlappungen sind rot. */
object PatchModule : PanelModule {
    override val id = "patch"
    override val title = "Patch"

    @Composable
    override fun Content(ctx: ModuleContext) {
        var query by remember { mutableStateOf("") }
        val q = query.trim()
        val conflicts = remember(ctx.fixtures) { patchConflicts(ctx.fixtures) }
        val rows = remember(ctx.fixtures, q) {
            ctx.fixtures
                .filter { q.isEmpty() || it.name.contains(q, true) || it.patchId.toString() == q }
                .sortedWith(compareBy({ it.universe }, { it.address }))
        }
        val order = rows.map { it.patchId }
        val sel = ctx.selection.selected

        PanelFrame(title, actions = { SearchField(query, { query = it }, Modifier.width(160.dp), "Filtern") }) {
            RightClickMenu(Modifier.fillMaxSize(), entries = { selectionEntries(ctx, order) }) {
                Box(Modifier.fillMaxSize()) {
                    LazyColumn(Modifier.fillMaxSize()) {
                        item {
                            Row(Modifier.fillMaxWidth().height(30.dp).background(Palette.Strip).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Head("ID", 48.dp)
                                Head("Name", null)
                                Head("Uni", 48.dp)
                                Head("Adresse", 110.dp)
                                Head("Kanäle", 64.dp)
                            }
                        }
                        items(rows, key = { it.patchId }) { f ->
                            val on = f.patchId in sel
                            val bad = f.patchId in conflicts
                            val base = if (on) Palette.Select.copy(alpha = 0.26f) else Palette.Bg
                            val hover = if (on) Palette.Select.copy(alpha = 0.36f) else Palette.Hover
                            Row(
                                Modifier.fillMaxWidth().height(30.dp).hoverFill(base, hover)
                                    .clickWithModifiers { ctrl, shift -> ctx.selection.click(f.patchId, order, ctrl, shift) }
                                    .padding(horizontal = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Cell("${f.patchId}", 48.dp, Palette.TextLo, true)
                                Cell(f.name, null, Palette.TextHi, false, bold = true)
                                Cell("${f.universe}", 48.dp, Palette.TextLo, true)
                                Cell("${f.address.toString().padStart(3, '0')}–${f.lastAddress().toString().padStart(3, '0')}", 110.dp, if (bad) Palette.Accent else Palette.TextHi, true)
                                Cell("${f.channels()}", 64.dp, Palette.TextLo, true)
                            }
                        }
                    }
                    if (rows.isEmpty()) Text("Leer", color = Palette.TextLo, fontSize = 12.sp, modifier = Modifier.align(Alignment.Center))
                    if (conflicts.isNotEmpty()) {
                        Text(
                            "${conflicts.size} überlappen", color = Palette.Accent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.align(Alignment.BottomEnd).padding(10.dp),
                        )
                    }
                }
            }
        }
    }

    @Composable
    private fun androidx.compose.foundation.layout.RowScope.Head(label: String, width: Dp?) {
        Text(
            label.uppercase(), color = Palette.TextLo, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.6.sp,
            modifier = if (width == null) Modifier.weight(1f) else Modifier.width(width),
        )
    }

    @Composable
    private fun androidx.compose.foundation.layout.RowScope.Cell(text: String, width: Dp?, color: androidx.compose.ui.graphics.Color, mono: Boolean, bold: Boolean = false) {
        Text(
            text, color = color, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            fontFamily = if (mono) FontFamily.Monospace else null,
            fontWeight = if (bold) FontWeight.SemiBold else null,
            modifier = if (width == null) Modifier.weight(1f) else Modifier.width(width),
        )
    }
}
