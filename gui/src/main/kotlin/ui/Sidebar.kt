package archx.gui.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import archx.gui.ui.components.ClickMenu
import archx.gui.ui.components.Glyph
import archx.gui.ui.components.Icon
import archx.gui.ui.components.IconButton
import archx.gui.ui.components.MenuEntry
import archx.gui.ui.components.RightClickMenu
import archx.gui.ui.components.StatusChip
import archx.gui.ui.components.ValueSlider
import archx.gui.ui.components.card
import archx.gui.ui.components.focusRing
import archx.gui.ui.components.hoverFill
import archx.gui.ui.components.rememberHover
import archx.gui.ui.modules.ModuleContext
import archx.gui.ui.theme.ControlShape
import archx.gui.ui.theme.Outfit
import archx.gui.ui.theme.Palette
import javax.imageio.ImageIO

private val SidebarWide = 232.dp
private val SidebarNarrow = 64.dp

/** Ein Eintrag der Seitenleiste. [menu] ist per Rechtsklick und über die drei Punkte erreichbar. */
class NavItem(val name: String, val glyph: Glyph, val hint: String?, val menu: () -> List<MenuEntry>)

/**
 * Navigation und Ausgabe. Oben die festen Ansichten nach Aufgabe, darunter die eigenen,
 * ganz unten immer sichtbar Grand Master, Blackout und Verbindung.
 */
@Composable
fun Sidebar(
    ctx: ModuleContext,
    sections: List<Pair<String, List<NavItem>>>,
    own: List<NavItem>,
    active: Int,
    narrow: Boolean,
    modeLabel: String?,
    onSelect: (Int) -> Unit,
    onToggle: () -> Unit,
    onNew: () -> Unit,
    onManage: () -> Unit,
) {
    Column(
        Modifier.width(if (narrow) SidebarNarrow else SidebarWide).fillMaxHeight().card().padding(horizontal = 10.dp, vertical = 12.dp),
    ) {
        Row(Modifier.fillMaxWidth().height(36.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = if (narrow) Arrangement.Center else Arrangement.Start) {
            if (!narrow) {
                val logo = remember { javax.imageio.ImageIO.read(Thread.currentThread().contextClassLoader.getResource("archx_logo.png")).toComposeImageBitmap() }
                Spacer(Modifier.width(6.dp))
                Image(logo, null, Modifier.size(26.dp))
                Text("ArchX", color = Palette.TextHi, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, fontFamily = Outfit, modifier = Modifier.padding(start = 9.dp))
                if (modeLabel != null) Text(
                    modeLabel, color = Palette.TextMid, fontSize = 12.sp, maxLines = 1,
                    modifier = Modifier.padding(start = 9.dp).border(1.dp, Palette.LineStrong, ControlShape).padding(horizontal = 8.dp, vertical = 2.dp),
                )
                Spacer(Modifier.weight(1f))
            }
            IconButton(Glyph.Sidebar, if (narrow) "Seitenleiste ausklappen" else "Seitenleiste einklappen", onToggle)
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            var i = 0
            for ((title, items) in sections) {
                SectionTitle(title, narrow)
                for (item in items) { val at = i++; NavRow(item, at == active, narrow) { onSelect(at) } }
            }
            SectionTitle("Eigene Ansichten", narrow) {
                if (own.isNotEmpty()) IconButton(Glyph.Gear, "Eigene Ansichten verwalten", onManage, Modifier.size(26.dp))
            }
            for (item in own) { val at = i++; NavRow(item, at == active, narrow) { onSelect(at) } }
            NavRow(NavItem("Neue Ansicht", Glyph.Plus, null) { emptyList() }, false, narrow, quiet = true, onClick = onNew)
        }
        OutputBlock(ctx, narrow)
    }
}

@Composable
private fun SectionTitle(text: String, narrow: Boolean, action: @Composable () -> Unit = {}) {
    if (narrow) { Spacer(Modifier.height(14.dp)); return }
    Row(Modifier.fillMaxWidth().padding(start = 12.dp, top = 12.dp).height(28.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, color = Palette.TextLo, fontSize = 12.sp, modifier = Modifier.weight(1f))
        action()
    }
}

@Composable
private fun NavRow(item: NavItem, on: Boolean, narrow: Boolean, quiet: Boolean = false, onClick: () -> Unit) {
    val (src, over) = rememberHover()
    val color = if (on) Palette.TextHi else if (quiet) Palette.TextLo else Palette.TextMid
    RightClickMenu(entries = item.menu) {
        Row(
            Modifier.fillMaxWidth().padding(vertical = 1.dp).height(36.dp).hoverable(src).focusRing(ControlShape).clip(ControlShape)
                .hoverFill(if (on) Palette.Strip else Color.Transparent, if (on) Palette.Strip else Palette.Inset)
                .semantics { selected = on; contentDescription = item.name }
                .clickable(role = Role.Tab, onClick = onClick)
                .padding(start = if (narrow) 0.dp else 12.dp, end = if (narrow) 0.dp else 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = if (narrow) Arrangement.Center else Arrangement.Start,
        ) {
            Icon(item.glyph, color, size = 16.dp)
            if (narrow) return@Row
            Text(item.name, color = color, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(start = 10.dp))
            // drei Punkte dort, wo man gerade ist; sonst die Taste, die hinführt.
            // Das Menü selbst hängt nicht am Hover, sonst ginge es zu, sobald der Zeiger hineinfährt.
            if (!quiet) ClickMenu(item.menu) { open ->
                if (on || over) IconButton(Glyph.More, "Menü für ${item.name}", open, Modifier.size(28.dp))
                else if (item.hint != null) Text(item.hint, color = Palette.TextLo, fontSize = 12.sp, modifier = Modifier.padding(end = 8.dp))
            }
        }
    }
}

/** Was auf die Bühne geht: gilt für jede Ansicht, deshalb steht es hier und nicht in einem Feld. */
@Composable
private fun OutputBlock(ctx: ModuleContext, narrow: Boolean) {
    val gm = ctx.master.gm
    val ink = if (!ctx.connected) Palette.TextLo else if (gm.blackout) Palette.Ink else Palette.TextHi
    val toggle = { gm.changeBlackout(!gm.blackout) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.height(2.dp))
        if (!narrow) ValueSlider("Grand", gm.level, { gm.changeLevel(it) }, Modifier.padding(horizontal = 8.dp), enabled = ctx.connected, big = true)
        Row(
            Modifier.fillMaxWidth().height(38.dp).focusRing(ControlShape).clip(ControlShape)
                .hoverFill(if (gm.blackout) Palette.Danger else Palette.Strip, if (gm.blackout) Palette.Danger else Palette.Hover)
                .semantics { selected = gm.blackout; contentDescription = "Blackout" }
                .clickable(enabled = ctx.connected, role = Role.Switch, onClick = toggle),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        ) {
            Icon(Glyph.Power, ink, size = 14.dp)
            if (!narrow) Text(if (gm.blackout) "Blackout aktiv" else "Blackout", color = ink, fontSize = 14.sp, fontWeight = FontWeight.Medium)
        }
        if (narrow) Box(Modifier.padding(vertical = 4.dp).size(8.dp).clip(CircleShape).background(if (ctx.connected) Palette.Ok else Palette.Danger).semantics { contentDescription = if (ctx.connected) "Verbunden" else "Getrennt" })
        else StatusChip(if (ctx.connected) "Verbunden" else "Getrennt", if (ctx.connected) Palette.Ok else Palette.Danger, Modifier.fillMaxWidth().padding(start = 10.dp, bottom = 2.dp))
    }
}
