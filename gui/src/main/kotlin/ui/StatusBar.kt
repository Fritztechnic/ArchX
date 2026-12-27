package archx.gui.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import archx.gui.panel.DMX_SIZE
import archx.gui.panel.channels
import archx.gui.panel.patchConflicts
import archx.gui.panel.slot
import archx.gui.ui.components.Glyph
import archx.gui.ui.components.IconButton
import archx.gui.ui.components.KeyCap
import archx.gui.ui.components.Modal
import archx.gui.ui.components.StatusChip
import archx.gui.ui.components.focusRing
import archx.gui.ui.components.hoverFill
import archx.gui.ui.modules.ModuleContext
import archx.gui.ui.theme.ControlShape
import archx.gui.ui.theme.Palette
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.delay

private val clock = DateTimeFormatter.ofPattern("HH:mm:ss")

/** Schmale Zeile ganz unten: Zustand der Anlage links, Kürzel und Uhr rechts. */
@Composable
fun StatusBar(ctx: ModuleContext, onKeys: () -> Unit) {
    val conflicts = remember(ctx.fixtures) { patchConflicts(ctx.fixtures).size }
    val universes = remember(ctx.fixtures) {
        ctx.fixtures.filter { it.slot() != null }.groupBy { it.universe }.toSortedMap().map { (u, l) -> "U$u ${l.sumOf { it.channels() }}/$DMX_SIZE" }
    }
    var now by remember { mutableStateOf(LocalTime.now()) }
    LaunchedEffect(Unit) { while (true) { now = LocalTime.now(); delay(500) } }
    BoxWithConstraints(Modifier.fillMaxWidth().height(30.dp).padding(horizontal = 12.dp)) {
        val roomy = maxWidth > 700.dp
        Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            StatusChip(if (ctx.connected) "Verbunden" else "Getrennt", if (ctx.connected) Palette.Ok else Palette.Danger)
            Note("${ctx.fixtures.size} Fixtures")
            if (roomy) Note(universes.take(4).joinToString("   ") + if (universes.size > 4) "   +${universes.size - 4}" else "")
            if (conflicts > 0) StatusChip("$conflicts Fixtures überlappen", Palette.Warn)
            Spacer(Modifier.weight(1f))
            if (roomy) Text(
                "Tastenkürzel", color = Palette.TextLo, fontSize = 12.sp,
                modifier = Modifier.focusRing(ControlShape).clip(ControlShape).hoverFill(Color.Transparent, Palette.Strip).clickable(role = Role.Button, onClick = onKeys).padding(horizontal = 9.dp, vertical = 3.dp),
            )
            Text(clock.format(now), color = Palette.TextMid, fontSize = 12.sp, fontWeight = FontWeight.Medium)
        }
    }
}

@Composable
private fun Note(text: String) { Text(text, color = Palette.TextLo, fontSize = 12.sp, maxLines = 1) }

private val keys = listOf(
    "Ansichten" to listOf("Ansicht wechseln" to "F1 – F12", "Seitenleiste ein- und ausklappen" to "Strg+B"),
    "Auswahl" to listOf("Alle auswählen" to "Strg+A", "Auswahl aufheben" to "Esc", "Dazunehmen" to "Strg+Klick", "Bereich auswählen" to "Shift+Klick", "Als Gruppe speichern" to "Strg+G"),
    "Werte" to listOf("Befehlszeile" to "Strg+K", "Fein regeln" to "Shift+Ziehen", "Schritt 1 % oder 10 %" to "Pfeile, Bild", "Genau eingeben" to "Klick auf die Zahl", "Patch rückgängig" to "Strg+Z"),
)

@Composable
fun KeysDialog(onClose: () -> Unit) {
    Modal(onClose, 440.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Tastenkürzel", color = Palette.TextHi, fontSize = 17.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
            IconButton(Glyph.Close, "Schließen", onClose, filled = true)
        }
        for ((title, list) in keys) {
            Text(title, color = Palette.TextLo, fontSize = 12.sp, modifier = Modifier.padding(top = 14.dp, bottom = 4.dp))
            for ((what, key) in list) Row(Modifier.fillMaxWidth().height(28.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(what, color = Palette.TextHi, fontSize = 13.sp, modifier = Modifier.weight(1f))
                KeyCap(key)
            }
        }
    }
}
