package archx.gui.ui.theme

import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.platform.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight

/** Nur noch für den Schriftzug. */
val Outfit = FontFamily(
    Font("fonts/Outfit-Regular.ttf", FontWeight.Normal),
    Font("fonts/Outfit-Medium.ttf", FontWeight.Medium),
    Font("fonts/Outfit-SemiBold.ttf", FontWeight.SemiBold),
    Font("fonts/Outfit-Bold.ttf", FontWeight.Bold),
)

/** Schrift der ganzen Oberfläche. Ziffern laufen über [Digits] gleich breit, damit Werte beim Ziehen nicht springen. */
val Rubik = FontFamily(
    Font("fonts/Rubik-Regular.ttf", FontWeight.Normal),
    Font("fonts/Rubik-Medium.ttf", FontWeight.Medium),
    Font("fonts/Rubik-SemiBold.ttf", FontWeight.SemiBold),
)
const val Digits = "tnum"

/** Material nur für Menüs und Fokus, alles andere zeichnet die [Palette]. */
@Composable
fun ArchXTheme(content: @Composable () -> Unit) {
    val base = Typography()
    MaterialTheme(
        colorScheme = darkColorScheme(
            surface = Palette.Strip,
            surfaceContainer = Palette.Strip,
            surfaceContainerHigh = Palette.Strip,
            onSurface = Palette.TextHi,
            background = Palette.Bg,
            primary = Palette.Brand,
        ),
        typography = base.copy(
            bodyLarge = base.bodyLarge.copy(fontFamily = Rubik),
            bodyMedium = base.bodyMedium.copy(fontFamily = Rubik),
            bodySmall = base.bodySmall.copy(fontFamily = Rubik),
            labelLarge = base.labelLarge.copy(fontFamily = Rubik),
            labelMedium = base.labelMedium.copy(fontFamily = Rubik),
            labelSmall = base.labelSmall.copy(fontFamily = Rubik),
            titleMedium = base.titleMedium.copy(fontFamily = Rubik),
        ),
    ) {
        // bewusst ersetzt statt gemischt: Material gibt sonst jedem Text 24sp Zeilenhöhe und Sperrung mit
        CompositionLocalProvider(LocalTextStyle provides TextStyle(fontFamily = Rubik, fontFeatureSettings = Digits), content = content)
    }
}
