package archx.gui.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.size
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.composed
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import archx.gui.ui.theme.Palette

/** Was ein Feld im Workspace zusätzlich kann: Modul wechseln, teilen, schließen. */
class PaneChrome(
    val moduleId: String,
    val modules: List<Pair<String, String>>,
    val pick: (String) -> Unit,
    val split: (horizontal: Boolean) -> Unit,
    val close: () -> Unit,
    val closeLabel: String,
)

val LocalPaneChrome = compositionLocalOf<PaneChrome?> { null }

/** Rahmen mit Titelzeile um ein Modul. [actions] landet rechts in der Titelzeile. */
@Composable
fun PanelFrame(title: String, modifier: Modifier = Modifier, actions: @Composable () -> Unit = {}, content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    val chrome = LocalPaneChrome.current
    Column(modifier.fillMaxSize().clip(shape).background(Palette.Panel).border(1.dp, Palette.Line, shape)) {
        Row(
            Modifier.fillMaxWidth().height(36.dp).padding(start = 14.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (chrome == null) {
                Text(title, color = Palette.TextMid, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            } else {
                ModulePicker(title, chrome, Modifier.weight(1f))
            }
            actions()
            if (chrome != null) PaneMenu(chrome)
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(Palette.Line))
        Box(Modifier.fillMaxSize()) { content() }
    }
}

@Composable
private fun ModulePicker(title: String, chrome: PaneChrome, modifier: Modifier) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        Row(
            Modifier.clip(RoundedCornerShape(6.dp)).clickable { open = true }.padding(horizontal = 8.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(title, color = Palette.TextHi, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            Text("▾", color = Palette.TextLo, fontSize = 10.sp)
        }
        DropdownMenu(open, { open = false }) {
            for ((id, name) in chrome.modules) {
                DropdownMenuItem(
                    text = { Text(name, color = if (id == chrome.moduleId) Palette.Brand else Palette.TextHi, fontSize = 12.sp) },
                    onClick = { open = false; chrome.pick(id) },
                )
            }
        }
    }
}

@Composable
private fun PaneMenu(chrome: PaneChrome) {
    var open by remember { mutableStateOf(false) }
    Box {
        Box(
            Modifier.size(26.dp).clip(RoundedCornerShape(6.dp)).clickable { open = true },
            contentAlignment = Alignment.Center,
        ) { Text("⋯", color = Palette.TextMid, fontSize = 15.sp) }
        DropdownMenu(open, { open = false }) {
            DropdownMenuItem(text = { Text("Rechts teilen", color = Palette.TextHi, fontSize = 12.sp) }, onClick = { open = false; chrome.split(true) })
            DropdownMenuItem(text = { Text("Unten teilen", color = Palette.TextHi, fontSize = 12.sp) }, onClick = { open = false; chrome.split(false) })
            DropdownMenuItem(text = { Text(chrome.closeLabel, color = Palette.Accent, fontSize = 12.sp) }, onClick = { open = false; chrome.close() })
        }
    }
}

/** Klick, der Strg und Shift mitliefert (für Mehrfachauswahl). */
fun Modifier.clickWithModifiers(onClick: (ctrl: Boolean, shift: Boolean) -> Unit): Modifier = composed {
    val latest by rememberUpdatedState(onClick)
    pointerInput(Unit) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false)
            val m = currentEvent.keyboardModifiers
            val up = waitForUpOrCancellation()
            if (up != null) {
                up.consume()
                latest(m.isCtrlPressed, m.isShiftPressed)
            }
        }
    }
}
