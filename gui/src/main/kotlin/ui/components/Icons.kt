package archx.gui.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Gezeichnete Symbole statt Schriftzeichen, damit sie auf jedem System gleich aussehen. */
enum class Glyph { ChevronDown, ChevronRight, ArrowUp, ArrowDown, More, Close, Check, Plus, Search, Undo }

/** Rein dekorativ: die Beschriftung für Screenreader gehört an die Taste drumherum. */
@Composable
fun Icon(glyph: Glyph, color: Color, modifier: Modifier = Modifier, size: Dp = 12.dp) {
    Canvas(modifier.size(size)) {
        val s = this.size.minDimension
        val stroke = Stroke(1.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        // Punkte als Anteile der Kantenlänge
        fun line(vararg p: Float) {
            val path = Path().apply {
                moveTo(p[0] * s, p[1] * s)
                for (i in 2 until p.size step 2) lineTo(p[i] * s, p[i + 1] * s)
            }
            drawPath(path, color, style = stroke)
        }
        when (glyph) {
            Glyph.ChevronDown -> line(.2f, .36f, .5f, .66f, .8f, .36f)
            Glyph.ChevronRight -> line(.36f, .2f, .66f, .5f, .36f, .8f)
            Glyph.ArrowUp -> { line(.5f, .88f, .5f, .14f); line(.2f, .44f, .5f, .14f, .8f, .44f) }
            Glyph.ArrowDown -> { line(.5f, .12f, .5f, .86f); line(.2f, .56f, .5f, .86f, .8f, .56f) }
            Glyph.More -> for (x in listOf(.15f, .5f, .85f)) drawCircle(color, s * .09f, Offset(x * s, s / 2))
            Glyph.Close -> { line(.2f, .2f, .8f, .8f); line(.8f, .2f, .2f, .8f) }
            Glyph.Check -> line(.12f, .54f, .4f, .8f, .88f, .24f)
            Glyph.Plus -> { line(.5f, .12f, .5f, .88f); line(.12f, .5f, .88f, .5f) }
            Glyph.Search -> { drawCircle(color, s * .3f, Offset(s * .42f, s * .42f), style = stroke); line(.64f, .64f, .9f, .9f) }
            Glyph.Undo -> {
                line(.34f, .12f, .1f, .36f, .34f, .6f)
                val path = Path().apply { moveTo(.1f * s, .36f * s); lineTo(.62f * s, .36f * s); cubicTo(1f * s, .36f * s, 1f * s, .88f * s, .62f * s, .88f * s); lineTo(.4f * s, .88f * s) }
                drawPath(path, color, style = stroke)
            }
        }
    }
}
