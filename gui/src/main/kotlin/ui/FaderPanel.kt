package archx.gui.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import archx.gui.panel.FaderPanelModel

private val Bg = Color(0xFF0A0A0C)
private val Surface = Color(0xFF131316)
private val Line = Color(0xFF26262C)
private val Track = Color(0xFF1C1C21)
private val TextHi = Color(0xFFECECEF)
private val TextLo = Color(0xFF8A8A94)
private val Red = Color(0xFFE5393F)
private val RedDeep = Color(0xFF6E1519)
private val Ok = Color(0xFF3DD68C)

@Composable
fun FaderPanel(model: FaderPanelModel, version: Int) {
    val connected = remember(version) { model.connected }
    val fixtures = remember(version) { model.fixtures }
    val values = remember(version) {
        fixtures.flatMap { f -> f.attributes.map { (f.patchId to it.name) to (model.valueOf(f.patchId, it.name) ?: 0f) } }.toMap()
    }

    Column(Modifier.fillMaxSize().background(Bg).padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("ARCHX", color = TextHi, fontSize = 18.sp, fontWeight = FontWeight.Bold, letterSpacing = 3.sp)
            Spacer(Modifier.weight(1f))
            Box(Modifier.size(8.dp).clip(CircleShape).background(if (connected) Ok else Red))
            Text(
                if (connected) "Verbunden" else "Getrennt - verbinde neu...",
                color = TextLo,
                fontSize = 13.sp,
                modifier = Modifier.padding(start = 8.dp),
            )
        }

        if (fixtures.isEmpty()) {
            Text("Keine Show vom Master empfangen", color = TextLo)
        } else {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                items(fixtures, key = { it.patchId }) { f ->
                    Column(
                        Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(Surface)
                            .border(BorderStroke(1.dp, Line), RoundedCornerShape(10.dp)),
                    ) {
                        Column(
                            Modifier.fillMaxWidth()
                                .background(Brush.horizontalGradient(listOf(RedDeep, Surface)))
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                        ) {
                            Text(f.name, color = TextHi, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                            Text("U${f.universe} / ${f.address}", color = TextLo, fontSize = 11.sp)
                        }
                        Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            for (a in f.attributes) {
                                val value = values[f.patchId to a.name] ?: 0f
                                Column(Modifier.width(60.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(
                                        "${(value * 100).toInt()} %",
                                        color = TextHi,
                                        fontSize = 12.sp,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(5.dp))
                                            .background(Track)
                                            .padding(horizontal = 8.dp, vertical = 3.dp),
                                    )
                                    Spacer(Modifier.height(10.dp))
                                    VerticalFader(
                                        value = value,
                                        enabled = connected,
                                        onValueChange = { model.setValueFromUser(f.patchId, a.name, it) },
                                    )
                                    Spacer(Modifier.height(10.dp))
                                    Text(a.name, color = TextLo, fontSize = 11.sp)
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
private fun VerticalFader(value: Float, enabled: Boolean, onValueChange: (Float) -> Unit) {
    val onChange by rememberUpdatedState(onValueChange)
    val isEnabled by rememberUpdatedState(enabled)

    fun toValue(y: Float, h: Float, handle: Float): Float {
        val travel = h - handle
        return if (travel <= 0f) 0f else (1f - (y - handle / 2) / travel).coerceIn(0f, 1f)
    }

    Canvas(
        Modifier
            .size(width = 48.dp, height = 300.dp)
            .pointerInput(Unit) {
                val handle = 20.dp.toPx()
                detectTapGestures { if (isEnabled) onChange(toValue(it.y, size.height.toFloat(), handle)) }
            }
            .pointerInput(Unit) {
                val handle = 20.dp.toPx()
                detectDragGestures { change, _ ->
                    if (isEnabled) {
                        change.consume()
                        onChange(toValue(change.position.y, size.height.toFloat(), handle))
                    }
                }
            },
    ) {
        val trackW = 6.dp.toPx()
        val handleW = size.width
        val handleH = 20.dp.toPx()
        val travel = size.height - handleH
        val cy = handleH / 2 + (1f - value) * travel
        val cx = size.width / 2
        val accent = if (enabled) Red else Line

        drawRoundRect(Track, Offset(cx - trackW / 2, 0f), Size(trackW, size.height), CornerRadius(trackW / 2))
        drawRoundRect(
            Brush.verticalGradient(listOf(accent, RedDeep), startY = cy, endY = size.height),
            Offset(cx - trackW / 2, cy),
            Size(trackW, size.height - cy),
            CornerRadius(trackW / 2),
        )
        for (i in 0..10) {
            val ty = handleH / 2 + i * travel / 10
            drawLine(Line, Offset(0f, ty), Offset(6.dp.toPx(), ty), strokeWidth = 1.dp.toPx())
            drawLine(Line, Offset(size.width - 6.dp.toPx(), ty), Offset(size.width, ty), strokeWidth = 1.dp.toPx())
        }
        drawRoundRect(
            if (enabled) Color(0xFFD9D9DE) else Color(0xFF3A3A42),
            Offset(cx - handleW * 0.3f, cy - handleH / 2),
            Size(handleW * 0.6f, handleH),
            CornerRadius(4.dp.toPx()),
        )
        drawLine(
            accent,
            Offset(cx - handleW * 0.3f + 6.dp.toPx(), cy),
            Offset(cx + handleW * 0.3f - 6.dp.toPx(), cy),
            strokeWidth = 2.dp.toPx(),
        )
    }
}
