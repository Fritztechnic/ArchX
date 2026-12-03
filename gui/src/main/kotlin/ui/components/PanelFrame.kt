package archx.gui.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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

/** Rahmen mit Titelzeile um ein Modul. [actions] landet rechts in der Titelzeile. */
@Composable
fun PanelFrame(title: String, modifier: Modifier = Modifier, actions: @Composable () -> Unit = {}, content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(6.dp)
    Column(modifier.fillMaxSize().clip(shape).background(Palette.Bg).border(1.dp, Palette.Line, shape)) {
        Row(
            Modifier.fillMaxWidth().height(34.dp).background(Palette.Strip).padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, color = Palette.TextMid, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            actions()
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(Palette.Line))
        Box(Modifier.fillMaxSize()) { content() }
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
