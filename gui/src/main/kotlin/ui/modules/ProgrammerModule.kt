package archx.gui.ui.modules

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import archx.gui.guilink.FixtureView
import archx.gui.panel.Hsv
import archx.gui.panel.Rgb
import archx.gui.panel.hsvToRgb
import archx.gui.panel.rgbToHsv
import archx.gui.ui.components.ColorPicker
import archx.gui.ui.components.EmptyState
import archx.gui.ui.components.Hint
import archx.gui.ui.components.PanelFrame
import archx.gui.ui.components.SmallButton
import archx.gui.ui.components.ValueSlider
import archx.gui.ui.components.XYPad
import archx.gui.ui.components.focusRing
import archx.gui.ui.theme.InnerShape
import archx.gui.ui.theme.Palette
import kotlin.math.abs
import kotlin.math.roundToInt

/** Zeigt die Werte der gewählten Fixtures. Unterschiedliche Werte erscheinen als Spanne, der Regler steht auf dem Mittel. */
object ProgrammerModule : PanelModule {
    override val id = "programmer"
    override val title = "Programmer"

    private class AttrState(val name: String, val targets: List<FixtureView>, val mean: Float, val spread: String?)

    private val quickColors = listOf(
        "Weiß" to Rgb(1f, 1f, 1f), "Warmweiß" to Rgb(1f, 0.72f, 0.42f), "Rot" to Rgb(1f, 0f, 0f), "Orange" to Rgb(1f, 0.4f, 0f),
        "Gelb" to Rgb(1f, 0.85f, 0f), "Grün" to Rgb(0f, 1f, 0f), "Cyan" to Rgb(0f, 1f, 1f), "Blau" to Rgb(0f, 0f, 1f),
        "Violett" to Rgb(0.45f, 0f, 1f), "Magenta" to Rgb(1f, 0f, 1f),
    )

    @Composable
    override fun Content(ctx: ModuleContext) {
        val sel = ctx.selection.selected
        val chosen = ctx.fixtures.filter { it.patchId in sel }

        val names = LinkedHashSet<String>()
        chosen.forEach { f -> f.attributes.forEach { names += it.name } }
        val attrs = names.associateWith { n ->
            val t = chosen.filter { f -> f.attributes.any { it.name == n } }
            val v = t.map { ctx.values[it.patchId to n] ?: 0f }
            AttrState(n, t, v.average().toFloat(), if (v.max() - v.min() > 0.005f) "${(v.min() * 100).roundToInt()}–${(v.max() * 100).roundToInt()}" else null)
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
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val levels = attrs.values.filter { it.name !in special }
                if (levels.isNotEmpty()) Group("Intensität") {
                    for (a in levels) {
                        ValueSlider(
                            a.name, a.mean, { set(a, it) }, enabled = ctx.connected, spread = a.spread,
                            color = Palette.attribute(a.name), big = a.name == "Dimmer",
                        )
                        if (a.name == "Dimmer") Row(Modifier.padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            for (v in listOf(0, 25, 50, 75, 100)) SmallButton(
                                "$v", { set(a, v / 100f) }, Modifier.weight(1f), enabled = ctx.connected,
                                active = a.spread == null && (a.mean * 100).roundToInt() == v,
                            )
                        }
                    }
                }
                if (hasColor) Group("Farbe") {
                    var hsv by remember { mutableStateOf(Hsv(0f, 1f, 1f)) }
                    val mean = Rgb(rgb[0]!!.mean, rgb[1]!!.mean, rgb[2]!!.mean)
                    val mine = hsvToRgb(hsv)
                    val inSync = abs(mine.r - mean.r) < 0.01f && abs(mine.g - mean.g) < 0.01f && abs(mine.b - mean.b) < 0.01f
                    val shown = if (inSync) hsv else rgbToHsv(mean)
                    fun setColor(c: Rgb) { set(rgb[0]!!, c.r); set(rgb[1]!!, c.g); set(rgb[2]!!, c.b) }
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                        for ((name, c) in quickColors) Hint(name) {
                            Box(
                                Modifier.size(24.dp).focusRing(CircleShape).clip(CircleShape).background(Color(c.r, c.g, c.b)).border(1.dp, Palette.LineStrong, CircleShape)
                                    .semantics { contentDescription = name }.clickable(enabled = ctx.connected, role = Role.Button) { hsv = rgbToHsv(c); setColor(c) },
                            )
                        }
                    }
                    ColorPicker(shown, enabled = ctx.connected, modifier = Modifier.padding(bottom = 4.dp), ratio = 2.2f, onChange = {
                        hsv = it
                        setColor(hsvToRgb(it))
                    })
                    for (a in rgb) ValueSlider(a!!.name, a.mean, { set(a, it) }, enabled = ctx.connected, spread = a.spread, color = Palette.attribute(a.name))
                }
                if (hasPanTilt) Group("Position", action = {
                    SmallButton("Mitte", { set(attrs["Pan"]!!, 0.5f); set(attrs["Tilt"]!!, 0.5f) }, enabled = ctx.connected)
                }) {
                    val pan = attrs["Pan"]!!
                    val tilt = attrs["Tilt"]!!
                    XYPad(
                        "Pan und Tilt",
                        x = pan.mean,
                        y = tilt.mean,
                        enabled = ctx.connected,
                        modifier = Modifier.padding(vertical = 4.dp).fillMaxWidth().aspectRatio(2f),
                        onChange = { x, y -> set(pan, x); set(tilt, y) },
                    )
                    ValueSlider("Pan", pan.mean, { set(pan, it) }, enabled = ctx.connected, spread = pan.spread)
                    ValueSlider("Tilt", tilt.mean, { set(tilt, it) }, enabled = ctx.connected, spread = tilt.spread)
                }
            }
        }
    }

    /** Abgesetzter Kasten für zusammengehörige Werte. */
    @Composable
    private fun Group(title: String, action: @Composable () -> Unit = {}, content: @Composable ColumnScope.() -> Unit) {
        Column(
            Modifier.fillMaxWidth().clip(InnerShape).background(Palette.Inset).padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(Modifier.fillMaxWidth().heightIn(min = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(title, color = Palette.TextLo, fontSize = 12.sp, modifier = Modifier.weight(1f))
                action()
            }
            content()
        }
    }
}
