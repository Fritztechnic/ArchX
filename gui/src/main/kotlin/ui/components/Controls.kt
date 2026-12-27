package archx.gui.ui.components

import archx.gui.ui.theme.Edge
import archx.gui.ui.theme.Console
import androidx.compose.foundation.focusable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.clickable
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import archx.gui.ui.theme.Palette
import kotlinx.coroutines.delay

/**
 * Taste im Onyx-Stil (Executor/Flash). Leuchtet bei [lit] ganz in [color], wie eine hinterleuchtete Taste; erste Zeile der Beschriftung groß. [onPress] kommt beim Drücken,
 * [onRelease] beim Loslassen, also auch als Momentary-Taste (Flash) nutzbar.
 */
@Composable
fun PadButton(
    label: String,
    lit: Boolean,
    onPress: () -> Unit,
    modifier: Modifier = Modifier,
    onRelease: () -> Unit = {},
    enabled: Boolean = true,
    color: Color = Palette.Level,
    size: Dp = 84.dp,
) {
    val press by rememberUpdatedState(onPress)
    val release by rememberUpdatedState(onRelease)
    val isEnabled by rememberUpdatedState(enabled)
    val shape = Edge
    // per Tastatur gehalten; muss auch bei Fokusverlust losgelassen werden, sonst hängt ein Flash
    var keyHeld by remember { mutableStateOf(false) }
    fun keyUp() { if (keyHeld) { keyHeld = false; release() } }
    DisposableEffect(Unit) { onDispose { keyUp() } }
    Column(
        modifier
            .size(size)
            .focusRing(shape)
            .clip(shape)
            .hoverFill(if (lit) color else Palette.Strip, if (lit) color else Palette.Hover)
            .semantics {
                role = Role.Button; contentDescription = label; selected = lit
                if (enabled) onClick { press(); release(); true } else disabled()
            }
            .onFocusChanged { if (!it.isFocused) keyUp() }
            .onKeyEvent { e ->
                if (e.key != Key.Enter && e.key != Key.NumPadEnter && e.key != Key.Spacebar) return@onKeyEvent false
                if (e.type == KeyEventType.KeyUp) keyUp()
                else if (e.type == KeyEventType.KeyDown && isEnabled && !keyHeld) { keyHeld = true; press() }
                true
            }
            .focusable(enabled)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    if (!isEnabled) return@awaitEachGesture
                    down.consume()
                    press()
                    do {
                        val e = awaitPointerEvent()
                        e.changes.forEach { it.consume() }
                    } while (e.changes.any { it.pressed })
                    release()
                }
            }
            .padding(8.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        val ink = when {
            !enabled -> Palette.TextLo
            lit -> Palette.Ink
            color == Palette.Danger -> color
            else -> Palette.TextHi
        }
        val lines = label.split('\n', limit = 2)
        Text(lines[0], color = ink, fontSize = 17.sp, fontWeight = FontWeight.Bold, lineHeight = 18.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (lines.size > 1) Text(lines[1], color = if (lit) Palette.Ink else Palette.TextMid, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Kleiner Status mit Punkt, z. B. "Verbunden". */
@Composable
fun StatusChip(text: String, color: Color, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(9.dp).background(color))
        Spacer(Modifier.width(7.dp))
        Text(text, color = Palette.TextHi, fontSize = 15.sp, maxLines = 1)
    }
}

/** Beschriftungsstreifen wie am Pult: schwarze Schrift auf hellem Klebeband, cyan wenn ausgewählt. */
@Composable
fun Tape(text: String, on: Boolean, modifier: Modifier = Modifier, side: String? = null) {
    Row(
        modifier.height(26.dp).background(if (on) Palette.Brand else Palette.Tape).padding(horizontal = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(text, color = Palette.Ink, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (side != null) Text(side, color = Palette.Ink, fontSize = 14.sp, maxLines = 1)
    }
}

/** Suchfeld mit Platzhalter und Löschen-Button. */
@Composable
fun SearchField(value: String, onValueChange: (String) -> Unit, modifier: Modifier = Modifier, placeholder: String = "Suchen") {
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        textStyle = TextStyle(color = Palette.TextHi, fontSize = 15.sp, fontFamily = Console),
        cursorBrush = SolidColor(Palette.Brand),
        modifier = modifier,
        decorationBox = { inner ->
            Row(
                Modifier
                    .clip(Edge)
                    .background(Palette.Inset)
                    .border(1.dp, Palette.Line, Edge)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Glyph.Search, Palette.TextLo, size = 13.dp)
                Spacer(Modifier.width(8.dp))
                Box(Modifier.weight(1f)) {
                    if (value.isEmpty()) Text(placeholder, color = Palette.TextLo, fontSize = 15.sp)
                    inner()
                }
                if (value.isNotEmpty()) {
                    Box(
                        Modifier.size(18.dp).clip(CircleShape).hoverFill(Color.Transparent, Palette.Hover)
                            .semantics { role = Role.Button; contentDescription = "Suche leeren" }.clickable { onValueChange("") },
                        contentAlignment = Alignment.Center,
                    ) { Icon(Glyph.Close, Palette.TextMid, size = 9.dp) }
                }
            }
        },
    )
}

/** Kleine Taste für Werkzeugleisten (Alle, Keine, ...). */
@Composable
fun SmallButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    active: Boolean = false,
    enabled: Boolean = true,
    icon: Glyph? = null,
) {
    val shape = Edge
    val color = if (!enabled) Palette.TextLo.copy(alpha = 0.6f) else if (active) Palette.Ink else Palette.TextHi
    Row(
        modifier
            .height(32.dp)
            .focusRing(shape)
            .clip(shape)
            .then(
                when {
                    !enabled -> Modifier
                    active -> Modifier.background(Palette.Brand)
                    else -> Modifier.hoverFill(Palette.Strip, Palette.Hover)
                },
            )
            .semantics { selected = active }
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        if (icon != null) Icon(icon, color, size = 11.dp)
        Text(text, color = color, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

@Stable
class ToastState {
    class Toast(val id: Long, val text: String, val error: Boolean)

    val items = mutableStateListOf<Toast>()
    private var next = 0L

    fun show(text: String, error: Boolean = false) {
        items += Toast(next++, text, error)
        if (items.size > 4) items.removeAt(0)
    }
}

/** Meldungen unten rechts, verschwinden nach ein paar Sekunden von selbst. */
@Composable
fun ToastHost(state: ToastState, modifier: Modifier = Modifier) {
    Column(modifier.width(280.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (t in state.items) {
            LaunchedEffect(t.id) {
                delay(if (t.error) 5000 else 2500)
                state.items.remove(t)
            }
            AnimatedVisibility(true, enter = fadeIn(), exit = fadeOut()) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(Edge)
                        .background(Palette.Strip)
                        .border(1.dp, if (t.error) Palette.Danger else Palette.LineStrong, Edge)
                        .clickable { state.items.remove(t) }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(if (t.error) Glyph.Close else Glyph.Check, if (t.error) Palette.Danger else Palette.Ok)
                    Text(t.text, color = Palette.TextHi, fontSize = 14.sp)
                }
            }
        }
    }
}
