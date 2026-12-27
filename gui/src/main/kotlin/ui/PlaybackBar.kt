package archx.gui.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import archx.gui.ui.components.Glyph
import archx.gui.ui.components.Icon
import archx.gui.ui.components.IconButton
import archx.gui.ui.components.PoolShape
import archx.gui.ui.components.RightClickMenu
import archx.gui.ui.components.VerticalFader
import archx.gui.ui.components.card
import archx.gui.ui.components.clickWithModifiers
import archx.gui.ui.components.hold
import archx.gui.ui.components.hoverFill
import archx.gui.ui.modules.ModuleContext
import archx.gui.ui.modules.groupEntries
import archx.gui.ui.modules.pressGroup
import archx.gui.ui.theme.Palette
import kotlin.math.roundToInt

private const val PerBank = 10

/** Zehn Gruppen-Master je Bank, Platz für Platz dieselben wie im Gruppen-Pool. Ausgeklappt mit Fader und Flash. */
@Composable
fun PlaybackBar(ctx: ModuleContext, tall: Boolean, modifier: Modifier = Modifier) {
    var bank by remember { mutableIntStateOf(0) }
    val last = (ctx.groups.groups.maxOfOrNull { it.slot } ?: 0)
    val banks = maxOf((last + PerBank - 1) / PerBank + 1, 2)
    Row(modifier.fillMaxHeight().card().padding(7.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        val next: @Composable () -> Unit = { IconButton(Glyph.ChevronRight, "Nächste Bank", { bank++ }, enabled = bank < banks - 1) }
        val prev: @Composable () -> Unit = { IconButton(Glyph.ChevronLeft, "Vorige Bank", { bank-- }, enabled = bank > 0) }
        Column(Modifier.width(70.dp).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Text("Bank ${bank + 1}", color = Palette.TextHi, fontSize = 13.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1)
            Row { prev(); next() }
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxHeight()) {
            val w = maxOf((maxWidth - 5.dp * (PerBank - 1)) / PerBank, if (tall) 108.dp else 88.dp)
            Row(Modifier.fillMaxHeight().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                for (i in 1..PerBank) {
                    val slot = bank * PerBank + i
                    key(slot) { Playback(ctx, slot, tall, Modifier.width(w)) }
                }
            }
        }
    }
}

@Composable
private fun Playback(ctx: ModuleContext, slot: Int, tall: Boolean, modifier: Modifier) {
    val g = ctx.groups.at(slot)
    val gm = ctx.master.gm
    val level = if (g == null) 0f else gm.groupLevel(g.name)
    val lit = g != null && g.ids.isNotEmpty() && ctx.selection.selected.containsAll(g.ids)
    val armed = ctx.console.verb?.takeIf { it == Verb.RECORD || g != null }
    RightClickMenu(modifier, entries = { groupEntries(ctx, slot) }) {
        Column(
            Modifier.fillMaxSize().clip(PoolShape).background(if (g == null) Color.Transparent else Palette.Inset)
                .border(1.dp, if (armed != null) Palette.Warn else if (lit) Palette.Primary else if (g == null) Palette.Line else Color.Transparent, PoolShape),
        ) {
            Column(
                Modifier.fillMaxWidth().then(if (tall && g != null) Modifier else Modifier.weight(1f))
                    .semantics { role = Role.Button; selected = lit; contentDescription = "Playback $slot ${g?.name ?: "frei"}" }
                    .clickWithModifiers { _, _ -> pressGroup(ctx, slot) }.padding(horizontal = 8.dp, vertical = 4.dp),
            ) {
                Row(Modifier.fillMaxWidth()) {
                    Text("$slot", color = Palette.TextLo, fontSize = 12.sp, lineHeight = 15.sp, modifier = Modifier.weight(1f))
                    if (g != null && !tall) Text("${(level * 100).roundToInt()} %", color = Palette.TextMid, fontSize = 12.sp, lineHeight = 15.sp)
                }
                if (g != null) Text(g.name, color = Palette.TextHi, fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (g == null) return@Column
            if (!tall) {
                Box(Modifier.fillMaxWidth().height(3.dp).background(Palette.Strip)) { Box(Modifier.fillMaxHeight().fillMaxWidth(level).background(Palette.Primary)) }
                return@Column
            }
            Row(Modifier.weight(1f).fillMaxWidth().padding(start = 7.dp, end = 7.dp, bottom = 7.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                BoxWithConstraints(Modifier.weight(1f)) {
                    VerticalFader("Master ${g.name}", level, ctx.connected, maxHeight, width = maxWidth, shape = PoolShape) { gm.setGroupLevel(g.name, it) }
                }
                val on = g.name in gm.flashing
                Column(
                    Modifier.weight(0.8f).fillMaxHeight().clip(PoolShape).hoverFill(if (on) Palette.Warn else Palette.Strip, if (on) Palette.Warn else Palette.Hover)
                        .hold("Flash ${g.name}", on, ctx.connected, { gm.flash(g.name, true) }, { gm.flash(g.name, false) }),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
                ) {
                    val ink = if (on) Palette.Ink else Palette.TextHi
                    Icon(Glyph.Bolt, ink, size = 15.dp)
                    Text("Flash", color = ink, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                }
            }
        }
    }
}
