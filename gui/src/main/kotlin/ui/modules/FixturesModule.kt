package archx.gui.ui.modules

import archx.gui.ui.components.rememberHover
import androidx.compose.foundation.hoverable
import androidx.compose.ui.graphics.luminance
import archx.gui.ui.components.Tape
import archx.gui.ui.theme.Console
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.ui.graphics.Color
import archx.gui.ui.components.EmptyState
import archx.gui.panel.outputColor
import kotlin.math.roundToInt
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import archx.gui.ui.components.PanelFrame
import archx.gui.ui.components.SearchField
import archx.gui.ui.components.RightClickMenu
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Alignment
import archx.gui.ui.components.clickWithModifiers
import archx.gui.ui.theme.Palette

@OptIn(ExperimentalLayoutApi::class)
object FixturesModule : PanelModule {
    override val id = "fixtures"
    override val title = "Fixtures"

    @Composable
    override fun Content(ctx: ModuleContext) {
        var query by remember { mutableStateOf("") }
        val shown = ctx.fixtures.filter {
            query.isBlank() || it.name.contains(query, true) || it.patchId.toString() == query.trim()
        }
        val order = shown.map { it.patchId }
        val sel = ctx.selection.selected

        PanelFrame(
            title,
            actions = {
                Text("${sel.size} / ${ctx.fixtures.size}", color = Palette.TextLo, fontSize = 14.sp, fontFamily = Console)
            },
        ) {
            RightClickMenu(Modifier.fillMaxSize(), entries = { selectionEntries(ctx, order) }) { Column(Modifier.fillMaxSize().padding(12.dp)) {
                SearchField(query, { query = it }, Modifier.fillMaxWidth(), "Suchen")
                Box(Modifier.height(12.dp))
                if (shown.isEmpty()) {
                    if (ctx.fixtures.isEmpty()) EmptyState("Keine Fixtures in der Show", noFixturesHint(ctx))
                    else EmptyState("Nichts gefunden", "Gesucht wird nach Name oder ID.")
                } else {
                    LazyVerticalGrid(
                        GridCells.Adaptive(104.dp),
                        Modifier.fillMaxSize(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        items(shown, key = { it.patchId }) { f ->
                            val on = f.patchId in sel
                            val dim = ctx.values[f.patchId to "Dimmer"]
                            val inBank = f.patchId in ctx.bank.ids
                            RightClickMenu(
                                onOpen = { if (!on) ctx.selection.replace(listOf(f.patchId)) },
                                entries = { selectionEntries(ctx, order) },
                            ) {
                                // das Feld leuchtet so, wie das Gerät gerade leuchtet
                                val light = outputColor(f.attributes.associate { it.name to (ctx.values[f.patchId to it.name] ?: 0f) })
                                val lamp = if (light == null) Palette.Strip else Color(maxOf(light.r, Palette.Strip.red), maxOf(light.g, Palette.Strip.green), maxOf(light.b, Palette.Strip.blue))
                                val (hoverSrc, over) = rememberHover()
                                val ink = if (lamp.luminance() > 0.18f) Palette.Ink else Palette.TextHi
                                Column(
                                    Modifier
                                        .fillMaxWidth()
                                        .hoverable(hoverSrc)
                                        .semantics { role = Role.Button; selected = on; contentDescription = "${f.name}, ID ${f.patchId}" }
                                        .clickWithModifiers { ctrl, shift -> ctx.selection.click(f.patchId, order, ctrl, shift) },
                                ) {
                                    Box(Modifier.fillMaxWidth().height(58.dp).background(lamp).then(if (on) Modifier.border(3.dp, Palette.Brand) else if (over) Modifier.border(1.dp, Palette.TextMid) else Modifier).padding(horizontal = 8.dp, vertical = 6.dp)) {
                                        Text("${f.patchId}", color = ink, fontSize = 30.sp, fontWeight = FontWeight.Black, lineHeight = 30.sp)
                                        if (dim != null) Text("${(dim * 100).roundToInt()}%", Modifier.align(Alignment.TopEnd), color = ink, fontSize = 15.sp)
                                        Text(
                                            (if (inBank) "Fader  " else "") + "${f.universe}.${f.address.toString().padStart(3, '0')}",
                                            Modifier.align(Alignment.BottomEnd), color = ink, fontSize = 13.sp, maxLines = 1,
                                        )
                                    }
                                    Tape(f.name, on, Modifier.fillMaxWidth())
                                }
                            }
                        }
                    }
                }
            } }
        }
    }
}
