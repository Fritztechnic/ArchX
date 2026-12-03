package archx.gui.ui.modules

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import archx.gui.ui.components.PanelFrame
import archx.gui.ui.components.clickWithModifiers
import archx.gui.ui.theme.Palette
import kotlin.math.roundToInt

/** Tabelle aller Fixtures mit Werten in Prozent. Klick wählt aus. */
object SheetModule : PanelModule {
    override val id = "sheet"
    override val title = "Tabelle"

    @Composable
    override fun Content(ctx: ModuleContext) {
        val cols = LinkedHashSet<String>()
        ctx.fixtures.forEach { f -> f.attributes.forEach { cols += it.name } }
        val order = ctx.fixtures.map { it.patchId }
        val sel = ctx.selection.selected

        PanelFrame(title) {
            Box(Modifier.fillMaxSize().horizontalScroll(rememberScrollState())) {
                LazyColumn(Modifier.fillMaxSize()) {
                    item {
                        Row(Modifier.height(28.dp).background(Palette.Strip), verticalAlignment = Alignment.CenterVertically) {
                            Cell("ID", 48.dp, head = true)
                            Cell("Name", 160.dp, head = true)
                            Cell("U.Adr", 80.dp, head = true)
                            cols.forEach { Cell(it, 64.dp, head = true, right = true) }
                        }
                    }
                    items(ctx.fixtures, key = { it.patchId }) { f ->
                        val on = f.patchId in sel
                        Row(
                            Modifier
                                .height(28.dp)
                                .background(if (on) Palette.Select.copy(alpha = 0.28f) else Palette.Bg)
                                .semantics { role = Role.Button; selected = on }
                                .clickWithModifiers { ctrl, shift -> ctx.selection.click(f.patchId, order, ctrl, shift) },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Cell("${f.patchId}", 48.dp, mono = true)
                            Cell(f.name, 160.dp)
                            Cell("${f.universe}.${f.address.toString().padStart(3, '0')}", 80.dp, mono = true)
                            cols.forEach { c ->
                                val v = ctx.values[f.patchId to c]
                                Cell(v?.let { (it * 100).roundToInt().toString() } ?: "", 64.dp, mono = true, right = true)
                            }
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun Cell(text: String, width: Dp, head: Boolean = false, mono: Boolean = false, right: Boolean = false) {
        Text(
            text,
            color = if (head) Palette.TextLo else Palette.TextHi,
            fontSize = if (head) 11.sp else 12.sp,
            fontFamily = if (mono) FontFamily.Monospace else FontFamily.Default,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = if (right) androidx.compose.ui.text.style.TextAlign.End else androidx.compose.ui.text.style.TextAlign.Start,
            modifier = Modifier.width(width).padding(horizontal = 8.dp),
        )
    }
}
