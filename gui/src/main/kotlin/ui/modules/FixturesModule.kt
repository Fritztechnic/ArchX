package archx.gui.ui.modules

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import archx.gui.panel.Rgb
import archx.gui.panel.outputColor
import archx.gui.ui.components.EmptyState
import archx.gui.ui.components.Glyph
import archx.gui.ui.components.Icon
import archx.gui.ui.components.PanelFrame
import archx.gui.ui.components.RightClickMenu
import archx.gui.ui.components.SearchField
import archx.gui.ui.components.SmallButton
import archx.gui.ui.components.clickWithModifiers
import archx.gui.ui.components.hoverFill
import archx.gui.ui.theme.InnerShape
import archx.gui.ui.theme.Palette
import kotlin.math.pow
import kotlin.math.roundToInt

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
            subtitle = if (sel.isEmpty()) "${ctx.fixtures.size} in der Show" else "${sel.size} von ${ctx.fixtures.size} gewählt",
            actions = {
                SearchField(query, { query = it }, Modifier.weight(1f, fill = false).width(190.dp), "Suchen")
                SmallButton("Alle", { ctx.selection.replace(order) }, enabled = order.isNotEmpty())
            },
        ) {
            RightClickMenu(Modifier.fillMaxSize(), entries = { selectionEntries(ctx, order) }) { Column(Modifier.fillMaxSize().padding(start = 12.dp, end = 12.dp, bottom = 12.dp)) {
                if (shown.isEmpty()) {
                    if (ctx.fixtures.isEmpty()) EmptyState("Keine Fixtures in der Show", noFixturesHint(ctx))
                    else EmptyState("Nichts gefunden", "Gesucht wird nach Name oder ID.", Glyph.Search)
                } else {
                    LazyVerticalGrid(
                        GridCells.Adaptive(118.dp),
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
                                // Punkt und Balken zeigen, wie das Gerät gerade leuchtet
                                val light = outputColor(f.attributes.associate { it.name to (ctx.values[f.patchId to it.name] ?: 0f) })
                                val lamp = if (light == null) Palette.Track else lampColor(light)
                                Column(
                                    Modifier
                                        .fillMaxWidth()
                                        .height(82.dp)
                                        .clip(InnerShape)
                                        .hoverFill(if (on) Palette.Raised else Palette.Inset, if (on) Palette.Raised else Palette.Strip)
                                        .border(1.dp, if (on) Palette.Primary else Palette.Line, InnerShape)
                                        .semantics { role = Role.Button; selected = on; contentDescription = "${f.name}, ID ${f.patchId}" }
                                        .clickWithModifiers { ctrl, shift -> ctx.selection.click(f.patchId, order, ctrl, shift) }
                                        .padding(horizontal = 10.dp, vertical = 9.dp),
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text("${f.patchId}", color = Palette.TextHi, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                                        Spacer(Modifier.weight(1f))
                                        if (inBank) Icon(Glyph.Sliders, Palette.TextLo, Modifier.padding(end = 7.dp), 12.dp)
                                        Box(Modifier.size(14.dp).clip(CircleShape).background(lamp).border(1.dp, Palette.LineStrong, CircleShape))
                                    }
                                    Spacer(Modifier.weight(1f))
                                    Text(f.name, color = Palette.TextHi, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text("${f.universe}.${f.address.toString().padStart(3, '0')}", color = Palette.TextLo, fontSize = 12.sp, maxLines = 1, modifier = Modifier.weight(1f))
                                        if (dim != null) Text("${(dim * 100).roundToInt()}", color = Palette.TextMid, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                                    }
                                    if (dim != null) Box(Modifier.padding(top = 4.dp).fillMaxWidth().height(3.dp).clip(CircleShape).background(Palette.Strip)) {
                                        Box(Modifier.fillMaxHeight().fillMaxWidth(dim.coerceIn(0f, 1f)).background(lamp))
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
    if (max <= 0f) return Palette.Track
    val gain = max.pow(0.45f) / max
    return lerp(Palette.Track, Color(c.r * gain, c.g * gain, c.b * gain), (max * 6f).coerceAtMost(1f))
}
