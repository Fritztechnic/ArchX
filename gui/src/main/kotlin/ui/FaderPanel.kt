package archx.gui.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toComposeImageBitmap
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import archx.gui.panel.FaderPanelModel
import javax.imageio.ImageIO
import kotlin.math.roundToInt

private val Bg = Color(0xFF0D0E10)
private val Strip = Color(0xFF16181C)
private val Inset = Color(0xFF0F1012)
private val Line = Color(0xFF24272D)
private val LineStrong = Color(0xFF353941)
private val TextHi = Color(0xFFE7E9EC)
private val TextMid = Color(0xFFA2A7AF)
private val TextLo = Color(0xFF6C717A)
private val Accent = Color(0xFFD93A3A)
private val Brand = Color(0xFF38B6FF)

private const val ChromeHeight = 210

@Composable
fun FaderPanel(model: FaderPanelModel, version: Int) {
    val connected = remember(version) { model.connected }
    val fixtures = remember(version) { model.fixtures }
    val values = remember(version) {
        fixtures.flatMap { f -> f.attributes.map { (f.patchId to it.name) to (model.valueOf(f.patchId, it.name) ?: 0f) } }.toMap()
    }

    Box(Modifier.fillMaxSize().background(Bg)) {
        Crossfade(targetState = connected && fixtures.isNotEmpty(), animationSpec = tween(400)) { ready ->
            if (!ready) {
                LoadingScreen(connected)
            } else {
                BoxWithConstraints(Modifier.fillMaxSize()) {
                    val faderHeight = (maxHeight - ChromeHeight.dp).coerceIn(160.dp, 520.dp)
                    Row(
                        Modifier.fillMaxHeight().horizontalScroll(rememberScrollState()).padding(20.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        for (f in fixtures) {
                            Column(
                                Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(Strip)
                                    .border(1.dp, Line, RoundedCornerShape(6.dp)),
                            ) {
                                Column(Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 10.dp)) {
                                    Text(f.name, color = TextHi, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        "U${f.universe}  ${f.address.toString().padStart(3, '0')}",
                                        color = TextLo,
                                        fontSize = 11.sp,
                                        fontFamily = FontFamily.Monospace,
                                        modifier = Modifier.padding(top = 2.dp),
                                    )
                                }
                                Box(Modifier.fillMaxWidth().height(1.dp).background(Line))
                                Row(Modifier.padding(horizontal = 8.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                    for (a in f.attributes) {
                                        val value = values[f.patchId to a.name] ?: 0f
                                        Column(Modifier.width(64.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                            Readout(value)
                                            Spacer(Modifier.height(10.dp))
                                            VerticalFader(
                                                label = "${f.name} ${a.name}",
                                                value = value,
                                                enabled = connected,
                                                height = faderHeight,
                                                onValueChange = { model.setValueFromUser(f.patchId, a.name, it) },
                                            )
                                            Spacer(Modifier.height(10.dp))
                                            Text(
                                                a.name,
                                                color = TextMid,
                                                fontSize = 11.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                textAlign = TextAlign.Center,
                                                modifier = Modifier.padding(horizontal = 2.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LoadingScreen(connected: Boolean) {
    val logo = remember { ImageIO.read(Thread.currentThread().contextClassLoader.getResource("archx_logo.png")).toComposeImageBitmap() }
    val t = rememberInfiniteTransition()
    val angle by t.animateFloat(0f, 360f, infiniteRepeatable(tween(2600, easing = LinearEasing)))
    val pulse by t.animateFloat(0f, 1f, infiniteRepeatable(tween(1800, easing = FastOutSlowInEasing), RepeatMode.Reverse))
    val dots by t.animateFloat(0f, 4f, infiniteRepeatable(tween(1600, easing = LinearEasing)))

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(280.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val c = center
                val r = size.minDimension / 2 - 6.dp.toPx()
                drawCircle(
                    Brush.radialGradient(
                        listOf(Brand.copy(alpha = 0.16f + 0.14f * pulse), Color.Transparent),
                        center = c,
                        radius = size.minDimension / 2,
                    ),
                    radius = size.minDimension / 2,
                )
                drawCircle(Line, radius = r, style = Stroke(1.dp.toPx()))
                rotate(angle, c) {
                    drawArc(
                        Brush.sweepGradient(
                            0f to Color.Transparent,
                            0.55f to Color.Transparent,
                            1f to Brand,
                            center = c,
                        ),
                        startAngle = 0f,
                        sweepAngle = 360f,
                        useCenter = false,
                        topLeft = Offset(c.x - r, c.y - r),
                        size = Size(r * 2, r * 2),
                        style = Stroke(3.dp.toPx(), cap = StrokeCap.Round),
                    )
                }
            }
            Image(
                logo,
                contentDescription = "ArchX",
                modifier = Modifier.size(150.dp).graphicsLayer {
                    val s = 1f + 0.015f * pulse
                    scaleX = s
                    scaleY = s
                },
            )
        }
        Spacer(Modifier.height(28.dp))
        val status = if (connected) "Warte auf Show" else "Verbinde mit Master"
        Row(Modifier.semantics { contentDescription = status }) {
            Text(status, color = TextMid, fontSize = 14.sp, letterSpacing = 0.5.sp)
            Text(".".repeat(dots.toInt()), color = TextMid, fontSize = 14.sp, modifier = Modifier.width(18.dp))
        }
    }
}

@Composable
private fun Readout(value: Float) {
    Box(
        Modifier
            .width(46.dp)
            .clip(RoundedCornerShape(4.dp))
            .background(Inset)
            .border(1.dp, Line, RoundedCornerShape(4.dp))
            .padding(vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            (value * 100).roundToInt().toString().padStart(3, ' '),
            color = TextHi,
            fontSize = 12.sp,
            fontFamily = FontFamily.Monospace,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
private fun VerticalFader(label: String, value: Float, enabled: Boolean, height: Dp, onValueChange: (Float) -> Unit) {
    val onChange by rememberUpdatedState(onValueChange)
    val isEnabled by rememberUpdatedState(enabled)
    val current by rememberUpdatedState(value)
    val focus = remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }

    fun toValue(y: Float, h: Float, cap: Float): Float {
        val travel = h - cap
        return if (travel <= 0f) 0f else (1f - (y - cap / 2) / travel).coerceIn(0f, 1f)
    }

    Canvas(
        Modifier
            .size(width = 48.dp, height = height)
            .clip(RoundedCornerShape(4.dp))
            .then(if (focused) Modifier.border(1.dp, LineStrong, RoundedCornerShape(4.dp)) else Modifier)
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
                val cap = 22.dp.toPx()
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
        val trackW = 4.dp.toPx()
        val capW = 30.dp.toPx()
        val capH = 22.dp.toPx()
        val travel = size.height - capH
        val cy = capH / 2 + (1f - value) * travel
        val cx = size.width / 2
        val fill = if (enabled) Accent else LineStrong

        drawRoundRect(Inset, Offset(cx - trackW / 2, 0f), Size(trackW, size.height), CornerRadius(trackW / 2))
        drawRoundRect(fill, Offset(cx - trackW / 2, cy), Size(trackW, size.height - cy), CornerRadius(trackW / 2))

        for (i in 0..20) {
            val ty = capH / 2 + i * travel / 20
            val major = i % 5 == 0
            val len = (if (major) 8.dp else 4.dp).toPx()
            val c = if (major) LineStrong else Line
            drawLine(c, Offset(0f, ty), Offset(len, ty), strokeWidth = 1.dp.toPx())
            drawLine(c, Offset(size.width - len, ty), Offset(size.width, ty), strokeWidth = 1.dp.toPx())
        }

        val capColor = if (enabled) Color(0xFFCFD3D8) else Color(0xFF3A3E45)
        drawRoundRect(capColor, Offset(cx - capW / 2, cy - capH / 2), Size(capW, capH), CornerRadius(3.dp.toPx()))
        drawLine(
            if (enabled) Color(0xFF15171A) else Color(0xFF1E2024),
            Offset(cx - capW / 2 + 5.dp.toPx(), cy),
            Offset(cx + capW / 2 - 5.dp.toPx(), cy),
            strokeWidth = 2.dp.toPx(),
        )
    }
}
