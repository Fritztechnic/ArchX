package archx.gui.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import archx.gui.ui.theme.ControlShape
import archx.gui.ui.theme.Digits
import archx.gui.ui.theme.Geist
import archx.gui.ui.theme.Palette
import kotlin.math.roundToInt

/** Zahlenanzeige 0..100 in einem kleinen Kasten. */
@Composable
fun Readout(value: Float, modifier: Modifier = Modifier, mixed: Boolean = false) {
    Box(
        modifier
            .width(46.dp)
            .clip(ControlShape)
            .background(Palette.Inset)
            .border(1.dp, Palette.Line, ControlShape)
            .padding(vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            if (mixed) "—" else (value * 100).roundToInt().toString(),
            color = if (mixed) Palette.Mixed else Palette.TextHi,
            fontSize = 12.sp,
            fontFamily = Geist,
            maxLines = 1,
            softWrap = false,
        )
    }
}

val LaneWidth = 60.dp
private val CapHeight = 44.dp

/** Bahnform für eine Reihe zusammengehöriger Fader: außen rund, innen fast gerade. */
fun laneShape(index: Int, count: Int): Shape {
    val l = if (index == 0) 18.dp else 5.dp
    val r = if (index == count - 1) 18.dp else 5.dp
    return RoundedCornerShape(topStart = l, bottomStart = l, topEnd = r, bottomEnd = r)
}

/** Fader als volle Bahn in Kanalfarbe. Oben in der Füllung sitzen Griff und Wert. */
@Composable
fun VerticalFader(label: String, value: Float, enabled: Boolean, height: Dp, color: Color = Palette.Level, width: Dp = LaneWidth, shape: Shape = laneShape(0, 1), onValueChange: (Float) -> Unit) {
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
            .clip(shape)
            .then(if (focused) Modifier.border(2.dp, Palette.Brand, shape) else Modifier)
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
        drawRect(Palette.Track)
        // bei 0 bleibt nur der Griff stehen, ohne Farbe: aus ist aus
        val lit = enabled && value > 0f
        val fill = if (lit) lerp(Palette.Track, color, 0.6f + 0.4f * value) else Color(0xFF3B3C3C)
        // unten schneidet die Bahnform ab, sichtbar rund ist nur die Oberkante
        val round = 10.dp.toPx()
        drawRoundRect(fill, Offset(0f, top), Size(size.width, size.height - top + round), CornerRadius(round))
        val ink = when {
            !enabled -> Palette.TextLo
            fill.luminance() > 0.18f -> Palette.Ink
            else -> Palette.TextHi
        }
        val bar = Size(20.dp.toPx(), 3.dp.toPx())
        drawRoundRect(ink.copy(alpha = 0.55f), Offset((size.width - bar.width) / 2, top + 7.dp.toPx()), bar, CornerRadius(bar.height / 2))
        val number = measurer.measure(
            (value * 100).roundToInt().toString(),
            TextStyle(color = ink, fontFamily = Geist, fontWeight = FontWeight.Medium, fontSize = 20.sp, fontFeatureSettings = Digits),
        )
        drawText(number, topLeft = Offset((size.width - number.size.width) / 2, top + 14.dp.toPx()))
    }
}
