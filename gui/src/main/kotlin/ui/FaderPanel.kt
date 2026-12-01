package archx.gui.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import archx.gui.panel.FaderPanelModel

@Composable
fun FaderPanel(model: FaderPanelModel, version: Int) {
    val connected = remember(version) { model.connected }
    val fixtures = remember(version) { model.fixtures }

    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            if (connected) "Verbunden" else "Getrennt - verbinde neu...",
            color = if (connected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
        )
        if (fixtures.isEmpty()) {
            Text("Keine Show vom Master empfangen")
        } else {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                items(fixtures, key = { it.patchId }) { f ->
                    Card {
                        Column(Modifier.padding(12.dp)) {
                            Text(f.name, style = MaterialTheme.typography.titleMedium)
                            Text("U${f.universe} / ${f.address}", style = MaterialTheme.typography.bodySmall)
                            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                for (a in f.attributes) {
                                    val value = model.valueOf(f.patchId, a.name) ?: 0f
                                    Column(Modifier.width(64.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text("${(value * 100).toInt()}%", style = MaterialTheme.typography.bodySmall)
                                        VerticalSlider(
                                            value = value,
                                            onValueChange = { model.setValueFromUser(f.patchId, a.name, it) },
                                            enabled = connected,
                                        )
                                        Text(a.name, style = MaterialTheme.typography.labelMedium)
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

// Material3 hat keinen senkrechten Slider, also den normalen um 270 Grad drehen
@Composable
private fun VerticalSlider(value: Float, onValueChange: (Float) -> Unit, enabled: Boolean) {
    Slider(
        value = value,
        onValueChange = onValueChange,
        valueRange = 0f..1f,
        enabled = enabled,
        modifier = Modifier
            .graphicsLayer {
                rotationZ = 270f
                transformOrigin = TransformOrigin(0f, 0f)
            }
            .layout { measurable, constraints ->
                val p = measurable.measure(
                    Constraints(
                        minWidth = 280.dp.roundToPx(),
                        maxWidth = 280.dp.roundToPx(),
                        minHeight = 48.dp.roundToPx(),
                        maxHeight = 48.dp.roundToPx(),
                    ),
                )
                layout(p.height, p.width) { p.place(-p.width, 0) }
            },
    )
}
