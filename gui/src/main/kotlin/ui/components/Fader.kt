package archx.gui.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import archx.gui.panel.parsePercent
import archx.gui.ui.theme.ControlShape
import archx.gui.ui.theme.Geist
import archx.gui.ui.theme.Palette
import kotlin.math.abs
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

val LaneWidth = 48.dp
private val CapHeight = 18.dp
private val ValueHeight = 24.dp

/** Wert als Zahl. Ein Klick darauf öffnet ein Feld für die genaue Eingabe. */
@Composable
fun ValueText(
    label: String,
    value: Float,
    enabled: Boolean,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    text: String = (value * 100).roundToInt().toString(),
    fontSize: TextUnit = 14.sp,
    align: Alignment = Alignment.CenterEnd,
) {
    var editing by remember { mutableStateOf(false) }
    Box(modifier, contentAlignment = align) {
        if (editing) {
            CellEdit((value * 100).roundToInt().toString(), Modifier.width(44.dp)) { t ->
                editing = false
                t?.let(::parsePercent)?.let(onValueChange)
            }
        } else Box(
            Modifier.widthIn(min = 40.dp).heightIn(min = 22.dp).clip(RoundedCornerShape(6.dp)).hoverFill(Color.Transparent, if (enabled) Palette.Hover else Color.Transparent)
                .semantics { contentDescription = "$label eingeben" }
                .clickable(enabled = enabled, role = Role.Button) { editing = true }
                .padding(horizontal = 5.dp),
            contentAlignment = align,
        ) { Text(text, color = if (enabled) Palette.TextHi else Palette.TextLo, fontSize = fontSize, fontWeight = FontWeight.Medium, maxLines = 1, softWrap = false) }
    }
}

/**
 * Fader mit Skala, Bahn und Kappe, oben der Wert zum Eintippen. [height] zählt die Zahl mit.
 * Klick setzt den Wert, Ziehen mit Shift regelt fein.
 */
@Composable
fun VerticalFader(label: String, value: Float, enabled: Boolean, height: Dp, color: Color = Palette.Level, width: Dp = LaneWidth, onValueChange: (Float) -> Unit) {
    val onChange by rememberUpdatedState(onValueChange)
    val isEnabled by rememberUpdatedState(enabled)
    val current by rememberUpdatedState(value)
    val focus = remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    val (hoverSrc, over) = rememberHover()

    fun toValue(y: Float, h: Float, cap: Float): Float {
        val travel = h - cap
        return if (travel <= 0f) 0f else (1f - (y - cap / 2) / travel).coerceIn(0f, 1f)
    }

    Column(Modifier.width(width), horizontalAlignment = Alignment.CenterHorizontally) {
        ValueText(label, value, enabled, onValueChange, Modifier.height(ValueHeight).fillMaxWidth(), align = Alignment.Center)
        Canvas(
            Modifier
                .size(width = width, height = height - ValueHeight)
                .hoverable(hoverSrc)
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
                        if (currentEvent.buttons.isSecondaryPressed) return@awaitEachGesture
                        focus.requestFocus()
                        if (!isEnabled) return@awaitEachGesture
                        val travel = (size.height - cap).coerceAtLeast(1f)
                        // wer die Kappe greift, verschiebt sie von dort aus, statt dass sie zum Zeiger springt
                        val onCap = abs(down.position.y - (cap / 2 + (1f - current) * travel)) <= cap / 2
                        var v = if (onCap || currentEvent.keyboardModifiers.isShiftPressed) current else toValue(down.position.y, size.height.toFloat(), cap)
                        if (v != current) onChange(v)
                        down.consume()
                        drag(down.id) {
                            val fine = if (currentEvent.keyboardModifiers.isShiftPressed) 0.15f else 1f
                            v -= it.positionChange().y / travel * fine
                            it.consume()
                            onChange(v.coerceIn(0f, 1f))
                        }
                    }
                },
        ) {
            val cap = Size((size.width - 14.dp.toPx()).coerceAtMost(34.dp.toPx()), CapHeight.toPx())
            val travel = size.height - cap.height
            val top = (1f - value) * travel
            val mid = size.width / 2
            val first = cap.height / 2
            // Skala: alle 10 %, die Viertel sind länger. Zu eng wird sie unleserlich, dann nur die Viertel.
            val fine = travel > 170.dp.toPx()
            fun tick(v: Float, len: Float, c: Color) {
                val y = first + (1f - v) * travel
                for (side in listOf(-1f, 1f)) drawLine(c, Offset(mid + side * 7.dp.toPx(), y), Offset(mid + side * (7.dp.toPx() + len), y), 1.dp.toPx())
            }
            if (fine) for (i in 1..9) if (i != 5) tick(i / 10f, 4.dp.toPx(), Palette.Hover)
            for (v in listOf(0f, 0.5f, 1f)) tick(v, 8.dp.toPx(), Palette.LineStrong)
            if (!fine) for (v in listOf(0.25f, 0.75f)) tick(v, 4.dp.toPx(), Palette.Hover)

            val w = 5.dp.toPx()
            val r = CornerRadius(w / 2)
            drawRoundRect(Palette.Raised, Offset(mid - w / 2, first), Size(w, travel), r)
            if (value > 0f) drawRoundRect(if (enabled) color else Palette.LineStrong, Offset(mid - w / 2, first + top), Size(w, travel - top), r)

            val at = Offset(mid - cap.width / 2, top)
            val round = CornerRadius(5.dp.toPx())
            drawRoundRect(Color.Black.copy(alpha = 0.35f), at + Offset(0f, 2.dp.toPx()), cap, round)
            drawRoundRect(if (!enabled) Color(0xFF4A4B4B) else if (over || focused) Color.White else Palette.Primary, at, cap, round)
            drawLine(Palette.Ink, Offset(at.x + 6.dp.toPx(), top + cap.height / 2), Offset(at.x + cap.width - 6.dp.toPx(), top + cap.height / 2), 1.5.dp.toPx())
            if (focused) drawRoundRect(Palette.TextHi, at - Offset(3.dp.toPx(), 3.dp.toPx()), Size(cap.width + 6.dp.toPx(), cap.height + 6.dp.toPx()), CornerRadius(8.dp.toPx()), style = Stroke(1.dp.toPx()))
        }
    }
}
