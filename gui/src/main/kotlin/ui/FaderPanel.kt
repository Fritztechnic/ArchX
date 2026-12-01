package archx.gui.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import archx.gui.panel.FaderPanelModel

@Composable
fun FaderPanel(model: FaderPanelModel, version: Int) {
    // version wird nur gelesen, damit Compose bei jeder Modelländerung neu zeichnet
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
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(fixtures, key = { it.patchId }) { f ->
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp)) {
                            Text(f.name, style = MaterialTheme.typography.titleMedium)
                            Text("Universum ${f.universe} / Adresse ${f.address}", style = MaterialTheme.typography.bodySmall)
                            for (a in f.attributes) {
                                val value = model.valueOf(f.patchId, a.name) ?: 0f
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(a.name, Modifier.weight(0.2f))
                                    Slider(
                                        value = value,
                                        onValueChange = { model.setValueFromUser(f.patchId, a.name, it) },
                                        valueRange = 0f..1f,
                                        enabled = connected,
                                        modifier = Modifier.weight(0.7f),
                                    )
                                    Text("${(value * 100).toInt()}%", Modifier.weight(0.1f))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
