package archx.gui.ui.modules

import archx.gui.ui.theme.Tile
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import archx.gui.panel.Rgb
import androidx.compose.ui.graphics.lerp
import kotlin.math.pow
import archx.gui.ui.components.rememberHover
import androidx.compose.foundation.hoverable
import androidx.compose.ui.graphics.luminance
import archx.gui.ui.theme.Rubik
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
                Text("${sel.size} / ${ctx.fixtures.size}", color = Palette.TextLo, fontSize = 12.sp, fontFamily = Rubik)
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
                        GridCells.Adaptive(116.dp),
                        Modifier.fillMaxSize(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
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
                                val lamp = if (light == null) Palette.Strip else lampColor(light)
                                val (hoverSrc, over) = rememberHover()
                                val ink = if (lamp.luminance() > 0.18f) Palette.Ink else Palette.TextHi
                                // Auswahl ist ein Ring mit Abstand, damit die Lichtfarbe unverfälscht bleibt
                                val ring = if (on) 5.dp else 0.dp
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .height(92.dp)
                                        .hoverable(hoverSrc)
                                        .then(if (on) Modifier.border(2.5.dp, Palette.Brand, Tile).padding(ring) else Modifier)
                                        .clip(if (on) RoundedCornerShape(11.dp) else Tile)
                                        .background(lamp)
                                        .then(if (over && !on) Modifier.border(1.5.dp, Palette.TextMid, Tile) else Modifier)
                                        .semantics { role = Role.Button; selected = on; contentDescription = "${f.name}, ID ${f.patchId}" }
                                        .clickWithModifiers { ctrl, shift -> ctx.selection.click(f.patchId, order, ctrl, shift) }
                                        .padding(horizontal = 12.dp - ring, vertical = 10.dp - ring),
                                ) {
                                    Text("${f.patchId}", color = ink, fontSize = 24.sp, fontWeight = FontWeight.Medium)
                                    if (dim != null) Text("${(dim * 100).roundToInt()}", Modifier.align(Alignment.TopEnd).padding(top = 3.dp), color = ink, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                                    Column(Modifier.align(Alignment.BottomStart)) {
                                        Text(f.name, color = ink, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text("${f.universe}.${f.address.toString().padStart(3, '0')}" + if (inBank) "  Fader" else "", color = ink, fontSize = 12.sp, maxLines = 1)
                                    }
                                }
                            }
                        }
                    }
                }
            } }
        }
    }
}

/** Lampenfarbe für den Schirm: Farbton bleibt, Helligkeit wird angehoben, weil 40 % Licht nicht wie 40 % Pixel aussehen. */
private fun lampColor(c: Rgb): Color {
    val max = maxOf(c.r, c.g, c.b)
    if (max <= 0f) return Palette.Strip
    val gain = max.pow(0.45f) / max
    return lerp(Palette.Strip, Color(c.r * gain, c.g * gain, c.b * gain), (max * 6f).coerceAtMost(1f))
}
