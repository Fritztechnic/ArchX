package archx.gui.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

/** Material nur für Menüs und Fokus, alles andere zeichnet die [Palette]. */
@Composable
fun ArchXTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            surface = Palette.Strip,
            surfaceContainer = Palette.Strip,
            surfaceContainerHigh = Palette.Strip,
            onSurface = Palette.TextHi,
            background = Palette.Bg,
            primary = Palette.Brand,
        ),
        content = content,
    )
}
