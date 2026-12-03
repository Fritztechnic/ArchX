package archx.gui.ui.modules

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import archx.gui.ui.components.PadButton
import archx.gui.ui.components.PanelFrame
import archx.gui.ui.components.VerticalFader
import archx.gui.ui.theme.Palette

/** Das Wichtigste auf einen Blick: Blackout, Voll, Null und ein Dimmer für die Auswahl. */
object MasterModule : PanelModule {
    override val id = "master"
    override val title = "Master"

    @Composable
    override fun Content(ctx: ModuleContext) {
        var blackout by remember { mutableStateOf(false) }
        val saved = remember { HashMap<Int, Float>() }
        val dimmers = ctx.fixtures.filter { f -> f.attributes.any { it.name == "Dimmer" } }
        val picked = ctx.selection.selected.filter { id -> dimmers.any { it.patchId == id } }
        val avg = if (picked.isEmpty()) 0f else picked.map { ctx.values[it to "Dimmer"] ?: 0f }.average().toFloat()

        PanelFrame(title) {
            Row(
                Modifier.fillMaxSize().horizontalScroll(rememberScrollState()).padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.Top,
            ) {
              Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PadButton("Blackout", blackout, enabled = ctx.connected, color = Palette.Accent, onPress = {
                    if (!blackout) {
                        dimmers.forEach { f -> saved[f.patchId] = ctx.values[f.patchId to "Dimmer"] ?: 0f; ctx.model.setValueFromUser(f.patchId, "Dimmer", 0f) }
                    } else {
                        saved.forEach { (id, v) -> ctx.model.setValueFromUser(id, "Dimmer", v) }
                        saved.clear()
                    }
                    blackout = !blackout
                })
                PadButton("Voll", false, enabled = ctx.connected && !blackout, color = Palette.Warn, onPress = {
                    dimmers.forEach { ctx.model.setValueFromUser(it.patchId, "Dimmer", 1f) }
                })
                PadButton("Alles 0", false, enabled = ctx.connected && !blackout, color = Palette.Brand, onPress = {
                    ctx.fixtures.forEach { f -> f.attributes.forEach { ctx.model.setValueFromUser(f.patchId, it.name, 0f) } }
                })
              }
              Box(Modifier.width(72.dp)) {
                VerticalFader("Auswahl", avg, ctx.connected && !blackout && picked.isNotEmpty(), 320.dp) { v ->
                    picked.forEach { ctx.model.setValueFromUser(it, "Dimmer", v) }
                }
              }
            }
        }
    }
}
