package archx.gui.ui.modules

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import archx.gui.guilink.FixtureView
import archx.gui.panel.Hsv
import archx.gui.panel.Rgb
import archx.gui.panel.hsvToRgb
import archx.gui.panel.rgbToHsv
import archx.gui.ui.components.ColorPicker
import archx.gui.ui.components.EmptyState
import archx.gui.ui.components.PanelFrame
import archx.gui.ui.components.ValueSlider
import archx.gui.ui.components.XYPad
import archx.gui.ui.theme.InnerShape
import archx.gui.ui.theme.Palette
import kotlin.math.abs

/** Zeigt die Werte der gewählten Fixtures. Unterschiedliche Werte werden gemittelt und als "gemischt" markiert. */
object ProgrammerModule : PanelModule {
    override val id = "programmer"
    override val title = "Programmer"

    private class AttrState(val name: String, val targets: List<FixtureView>, val mean: Float, val mixed: Boolean)

    @Composable
    override fun Content(ctx: ModuleContext) {
        val sel = ctx.selection.selected
        val chosen = ctx.fixtures.filter { it.patchId in sel }

        val names = LinkedHashSet<String>()
        chosen.forEach { f -> f.attributes.forEach { names += it.name } }
        val attrs = names.associateWith { n ->
            val t = chosen.filter { f -> f.attributes.any { it.name == n } }
            val v = t.map { ctx.values[it.patchId to n] ?: 0f }
            AttrState(n, t, v.average().toFloat(), (v.max() - v.min()) > 0.005f)
        }

        fun set(a: AttrState, value: Float) = a.targets.forEach { ctx.model.setValueFromUser(it.patchId, a.name, value) }

        PanelFrame(
            title,
            subtitle = if (chosen.isEmpty()) null else chosen.take(3).joinToString(", ") { it.name } + if (chosen.size > 3) " und ${chosen.size - 3} weitere" else "",
        ) {
            if (chosen.isEmpty()) {
                EmptyState("Nichts ausgewählt", "Klicke Fixtures an oder tippe unten zum Beispiel 1 thru 5. Hier erscheinen dann Farbe, Position und alle Werte.")
                return@PanelFrame
            }
            val rgb = listOf("Red", "Green", "Blue").map { attrs[it] }
            val hasColor = rgb.all { it != null }
            val hasPanTilt = attrs["Pan"] != null && attrs["Tilt"] != null
            val special = buildSet {
                if (hasColor) addAll(listOf("Red", "Green", "Blue"))
                if (hasPanTilt) addAll(listOf("Pan", "Tilt"))
            }

            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                val levels = attrs.values.filter { it.name !in special }
                if (levels.isNotEmpty()) Group(null) {
                    for (a in levels) ValueSlider(
                        a.name, a.mean, { set(a, it) }, enabled = ctx.connected, mixed = a.mixed,
                        color = Palette.attribute(a.name), big = a.name == "Dimmer",
                    )
                }
                if (hasColor) Group("Farbe") {
                    var hsv by remember { mutableStateOf(Hsv(0f, 1f, 1f)) }
                    val mean = Rgb(rgb[0]!!.mean, rgb[1]!!.mean, rgb[2]!!.mean)
                    val mine = hsvToRgb(hsv)
                    val inSync = abs(mine.r - mean.r) < 0.01f && abs(mine.g - mean.g) < 0.01f && abs(mine.b - mean.b) < 0.01f
                    val shown = if (inSync) hsv else rgbToHsv(mean)
                    ColorPicker(shown, enabled = ctx.connected, modifier = Modifier.widthIn(max = 320.dp), onChange = {
                        hsv = it
                        val c = hsvToRgb(it)
                        set(rgb[0]!!, c.r)
                        set(rgb[1]!!, c.g)
                        set(rgb[2]!!, c.b)
                    })
                    for (a in rgb) ValueSlider(a!!.name, a.mean, { set(a, it) }, enabled = ctx.connected, mixed = a.mixed, color = Palette.attribute(a.name))
                }
                if (hasPanTilt) Group("Position") {
                    val pan = attrs["Pan"]!!
                    val tilt = attrs["Tilt"]!!
                    XYPad(
                        "Pan und Tilt",
                        x = pan.mean,
                        y = tilt.mean,
                        enabled = ctx.connected,
                        modifier = Modifier.widthIn(max = 320.dp).fillMaxWidth().aspectRatio(1.5f),
                        onChange = { x, y -> set(pan, x); set(tilt, y) },
                    )
                    ValueSlider("Pan", pan.mean, { set(pan, it) }, enabled = ctx.connected, mixed = pan.mixed)
                    ValueSlider("Tilt", tilt.mean, { set(tilt, it) }, enabled = ctx.connected, mixed = tilt.mixed)
                }
            }
        }
    }

    /** Abgesetzter Kasten für zusammengehörige Werte. */
    @Composable
    private fun Group(title: String?, content: @Composable ColumnScope.() -> Unit) {
        Column(
            Modifier.fillMaxWidth().clip(InnerShape).background(Palette.Inset).padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (title != null) Text(title, color = Palette.TextLo, fontSize = 12.sp)
            content()
        }
    }
}
