package archx.gui.ui.modules

import archx.gui.panel.Channel
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import archx.gui.panel.FxTemplate
import archx.gui.panel.ParamGroup
import archx.gui.panel.Wave
import archx.gui.panel.paramGroup
import archx.gui.ui.components.EmptyState
import archx.gui.ui.components.Glyph
import archx.gui.ui.components.PanelFrame
import archx.gui.ui.components.PoolCell
import archx.gui.ui.components.PoolGrid
import archx.gui.ui.components.PoolTab
import archx.gui.ui.components.PoolTabs
import archx.gui.ui.components.Segmented
import archx.gui.ui.components.SmallButton
import archx.gui.ui.components.Stepper
import archx.gui.ui.components.ValueSlider
import archx.gui.ui.theme.Palette

private val beatSteps = listOf(0.5f to "½", 1f to "1", 2f to "2", 4f to "4", 8f to "8", 16f to "16")

/** Fertige Effekte für die Auswahl. Sie stehen im Programmer und lassen sich mit in einen Cue aufnehmen. */
object EffectsModule : PanelModule {
    override val id = "effects"
    override val title = "Effekte"

    @Composable
    override fun Content(ctx: ModuleContext) {
        val c = ctx.console
        val prog = ctx.programmer
        val sel = ctx.selection.selected.toList()
        var current by remember { mutableStateOf<FxTemplate?>(null) }
        var size by remember { mutableStateOf(0.5f) }
        var beats by remember { mutableStateOf(4f) }
        var spread by remember { mutableStateOf(1f) }
        var backwards by remember { mutableStateOf(false) }

        // alles in dieser Parametergruppe, was bei der Auswahl gerade schwingt
        val moving = ctx.fixtures.filter { it.patchId in ctx.selection.selected }.flatMap { f -> f.attributes.map { it.name }.filter { paramGroup(it) == c.param && prog.fx(f.patchId, it) != null }.map { f.patchId to it } }
        LaunchedEffect(ctx.selection.selected, c.param) {
            current = null
            moving.firstOrNull()?.let { prog.fx(it.first, it.second) }?.let { size = it.size; beats = it.beats }
        }
        fun update() {
            val t = current
            if (t != null) t.apply(prog, sel, size, beats, spread, backwards)
            else for ((id, a) in moving) prog.fx(id, a)?.let { prog.setFx(id, a, it.copy(size = size, beats = beats)) }
        }
        fun start(t: FxTemplate) {
            when {
                sel.isEmpty() -> ctx.toasts.show("Wähle zuerst Fixtures")
                t.parts.none { p -> sel.any { ctx.has(it, p.attribute) } } -> ctx.toasts.show("${t.group.label} gibt es bei dieser Auswahl nicht", error = true)
                else -> { for ((id, a) in moving) if (t.parts.none { it.attribute == a }) prog.setFx(id, a, null); current = t; update() }
            }
        }

        PanelFrame(title, actions = { SmallButton("Effekt stoppen", { for ((id, a) in moving) prog.setFx(id, a, null); current = null }, enabled = moving.isNotEmpty()) }) {
            Column(Modifier.fillMaxSize()) {
                val templates = FxTemplate.all.filter { it.group == c.param }
                Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 10.dp)) {
                    if (templates.isEmpty()) EmptyState("Keine Effekte für ${c.param.label}", "Wähle unten eine andere Parametergruppe.", Glyph.Wave)
                    else BoxWithConstraints(Modifier.fillMaxSize()) {
                        PoolGrid((maxWidth / 112.dp).toInt().coerceIn(2, 8)) {
                            items(templates.size) { i ->
                                val t = templates[i]
                                PoolCell(i + 1, t.name, { start(t) }, lit = current === t && moving.isNotEmpty())
                            }
                        }
                    }
                }
                Preview(ctx, moving)
                Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    ValueSlider("Größe", size, { size = it; update() }, Modifier.fillMaxWidth())
                    ValueSlider("Versatz", spread, { spread = it; update() }, Modifier.fillMaxWidth(), enabled = current != null || moving.isEmpty())
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                        Text("Beats", color = Palette.TextMid, fontSize = 13.sp, modifier = Modifier.width(56.dp))
                        Segmented(beatSteps, beats, { beats = it; update() })
                        SmallButton("Rückwärts", { backwards = !backwards; update() }, active = backwards, enabled = current != null || moving.isEmpty())
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Stepper("BPM", ctx.playback.bpm, 20..300, ctx.playback::changeBpm)
                        SmallButton("Tap", { ctx.playback.tap(System.currentTimeMillis()) })
                    }
                }
                PoolTabs(ParamGroup.entries.map { PoolTab(it, it.label, FxTemplate.all.count { t -> t.group == it }, it.letter) }, c.param, { c.param = it })
            }
        }
    }

    /** Ein Balken je Fixture, so läuft der Effekt gerade über die Auswahl. */
    @Composable
    private fun Preview(ctx: ModuleContext, moving: List<Channel>) {
        val attribute = moving.firstOrNull()?.second ?: return
        val levels = ctx.selection.selected.filter { id -> id to attribute in moving }.map { ctx.values[it to attribute] ?: 0f }
        Canvas(Modifier.fillMaxWidth().height(54.dp).padding(horizontal = 14.dp, vertical = 4.dp)) {
            val gap = 3.dp.toPx()
            val w = (size.width - gap * (levels.size - 1)) / levels.size
            levels.forEachIndexed { i, v ->
                val x = i * (w + gap)
                drawRoundRect(Palette.Strip, Offset(x, 0f), Size(w, size.height), CornerRadius(4.dp.toPx()))
                val h = (size.height * v).coerceAtLeast(2.dp.toPx())
                drawRoundRect(Palette.attribute(attribute), Offset(x, size.height - h), Size(w, h), CornerRadius(4.dp.toPx()))
            }
        }
    }
}
