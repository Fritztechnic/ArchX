package archx.gui.ui.components

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.graphics.lerp
import archx.gui.ui.theme.Edge
import archx.gui.ui.theme.Console
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import archx.gui.ui.theme.Palette
import kotlin.math.roundToInt

/** Zahlenanzeige 0..100 in einem kleinen Kasten. */
@Composable
fun Readout(value: Float, modifier: Modifier = Modifier, mixed: Boolean = false) {
    Box(
        modifier
            .width(46.dp)
            .clip(Edge)
            .background(Palette.Inset)
            .border(1.dp, Palette.Line, Edge)
            .padding(vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            if (mixed) "—" else (value * 100).roundToInt().toString(),
            color = if (mixed) Palette.Mixed else Palette.TextHi,
            fontSize = 14.sp,
            fontFamily = Console,
            maxLines = 1,
            softWrap = false,
        )
    }
}

val LaneWidth = 58.dp
private val CapHeight = 28.dp

/** Fader als volle Bahn, die mit dem Wert heller wird. Der Wert steht auf der Kappe. */
@Composable
fun VerticalFader(label: String, value: Float, enabled: Boolean, height: Dp, color: Color = Palette.Level, width: Dp = LaneWidth, onValueChange: (Float) -> Unit) {
    val onChange by rememberUpdatedState(onValueChange)
    val isEnabled by rememberUpdatedState(enabled)
    val current by rememberUpdatedState(value)
    val focus = remember { FocusRequester() }
    val measurer = rememberTextMeasurer()
    var focused by remember { mutableStateOf(false) }

    fun toValue(y: Float, h: Float, cap: Float): Float {
        val travel = h - cap
        return if (travel <= 0f) 0f else (1f - (y - cap / 2) / travel).coerceIn(0f, 1f)
    }

    Canvas(
        Modifier
            .size(width = width, height = height)
            .clip(Edge)
            .then(if (focused) Modifier.border(2.dp, Palette.Brand, Edge) else Modifier)
            .semantics {
                contentDescription = label
                progressBarRangeInfo = ProgressBarRangeInfo(value, 0f..1f)
                setProgress { v -> if (isEnabled) onChange(v.coerceIn(0f, 1f)); isEnabled }
            }
            .focusRequester(focus)
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .onKeyEvent { e ->
                if (!isEnabled || e.type != KeyEventType.KeyDown) return@onKeyEvent false
                val step = when (e.key) {
                    Key.DirectionUp -> 0.01f
                    Key.DirectionDown -> -0.01f
                    Key.PageUp -> 0.1f
                    Key.PageDown -> -0.1f
                    else -> null
                }
                when {
                    step != null -> onChange((current + step).coerceIn(0f, 1f))
                    e.key == Key.Home -> onChange(1f)
                    e.key == Key.MoveEnd -> onChange(0f)
                    else -> return@onKeyEvent false
                }
                true
            }
            .pointerInput(Unit) {
                val cap = CapHeight.toPx()
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    focus.requestFocus()
                    if (!isEnabled) return@awaitEachGesture
                    onChange(toValue(down.position.y, size.height.toFloat(), cap))
                    down.consume()
                    drag(down.id) {
                        it.consume()
                        onChange(toValue(it.position.y, size.height.toFloat(), cap))
                    }
                }
            },
    ) {
        val capH = CapHeight.toPx()
        val travel = size.height - capH
        val top = (1f - value) * travel
        drawRect(Palette.Inset)
        for (i in 1..3) {
            val y = capH / 2 + i * travel / 4
            drawLine(Palette.Line, Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
        }
        val lane = if (enabled) lerp(Palette.Inset, color, 0.3f + 0.55f * value) else Palette.Strip
        drawRect(lane, Offset(0f, top + capH / 2), Size(size.width, size.height - top - capH / 2))
        drawRect(Color.Black, Offset(0f, top - 2.dp.toPx()), Size(size.width, capH + 4.dp.toPx()))
        drawRect(if (enabled) Palette.TextHi else Palette.Raised, Offset(0f, top), Size(size.width, capH))
        val number = measurer.measure(
            (value * 100).roundToInt().toString(),
            TextStyle(color = if (enabled) Palette.Ink else Palette.TextLo, fontFamily = Console, fontWeight = FontWeight.Black, fontSize = 22.sp),
        )
        drawText(number, topLeft = Offset((size.width - number.size.width) / 2, top + (capH - number.size.height) / 2))
    }
}
