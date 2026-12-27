package archx.gui.ui.components

import archx.gui.ui.theme.Outfit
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
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import archx.gui.ui.theme.Palette
import kotlinx.coroutines.delay

/**
 * Taste im Onyx-Stil (Executor/Flash). LED oben zeigt [lit]. [onPress] kommt beim Drücken,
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
    size: Dp = 72.dp,
) {
    val press by rememberUpdatedState(onPress)
    val release by rememberUpdatedState(onRelease)
    val isEnabled by rememberUpdatedState(enabled)
    val shape = RoundedCornerShape(8.dp)
    // per Tastatur gehalten; muss auch bei Fokusverlust losgelassen werden, sonst hängt ein Flash
    var keyHeld by remember { mutableStateOf(false) }
    fun keyUp() { if (keyHeld) { keyHeld = false; release() } }
    DisposableEffect(Unit) { onDispose { keyUp() } }
    Column(
        modifier
            .size(size)
            .focusRing(shape)
            .clip(shape)
            .hoverFill(if (lit) color.copy(alpha = 0.22f) else Palette.Strip, if (lit) color.copy(alpha = 0.32f) else Palette.Hover)
            .border(1.dp, if (lit) color else Palette.Line, shape)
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
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Box(Modifier.width(18.dp).height(3.dp).clip(CircleShape).background(if (lit && enabled) color else Palette.LineStrong))
        Text(
            label,
            color = if (enabled) Palette.TextHi else Palette.TextLo,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Kleiner Status mit Punkt, z. B. "Verbunden". */
@Composable
fun StatusChip(text: String, color: Color, modifier: Modifier = Modifier) {
    Row(
        modifier
            .clip(RoundedCornerShape(50))
            .background(Palette.Inset)
            .border(1.dp, Palette.Line, RoundedCornerShape(50))
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(7.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(7.dp))
        Text(text, color = Palette.TextMid, fontSize = 12.sp, maxLines = 1)
    }
}

/** Suchfeld mit Platzhalter und Löschen-Button. */
@Composable
fun SearchField(value: String, onValueChange: (String) -> Unit, modifier: Modifier = Modifier, placeholder: String = "Suchen") {
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        textStyle = TextStyle(color = Palette.TextHi, fontSize = 13.sp, fontFamily = Outfit),
        cursorBrush = SolidColor(Palette.Brand),
        modifier = modifier,
        decorationBox = { inner ->
            Row(
                Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(Palette.Inset)
                    .border(1.dp, Palette.Line, RoundedCornerShape(8.dp))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Glyph.Search, Palette.TextLo, size = 13.dp)
                Spacer(Modifier.width(8.dp))
                Box(Modifier.weight(1f)) {
                    if (value.isEmpty()) Text(placeholder, color = Palette.TextLo, fontSize = 13.sp)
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
    val shape = RoundedCornerShape(6.dp)
    val color = if (!enabled) Palette.TextLo.copy(alpha = 0.6f) else if (active) Palette.TextHi else Palette.TextMid
    Row(
        modifier
            .height(32.dp)
            .focusRing(shape)
            .clip(shape)
            .then(
                when {
                    !enabled -> Modifier
                    active -> Modifier.hoverFill(Palette.Select.copy(alpha = 0.26f), Palette.Select.copy(alpha = 0.36f))
                    else -> Modifier.hoverFill(Palette.Strip, Palette.Hover)
                },
            )
            .border(1.dp, if (active && enabled) Palette.Select else Palette.Line, shape)
            .semantics { selected = active }
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        if (icon != null) Icon(icon, color, size = 11.dp)
        Text(text, color = color, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1)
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
                        .clip(RoundedCornerShape(6.dp))
                        .background(Palette.Strip)
                        .border(1.dp, if (t.error) Palette.Danger else Palette.LineStrong, RoundedCornerShape(6.dp))
                        .clickable { state.items.remove(t) }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(if (t.error) Glyph.Close else Glyph.Check, if (t.error) Palette.Danger else Palette.Ok)
                    Text(t.text, color = Palette.TextHi, fontSize = 12.sp)
                }
            }
        }
    }
}
