package archx.gui.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.Color

/**
 * Alle Farben an einer Stelle. Schwarz ist die Bühne: Panels haben keine eigene Fläche, nur Licht und Bedienung
 * heben sich ab. [Brand] heißt "ausgewählt", [TextHi] als Fläche heißt "aktive Ansicht oder Schalter".
 * Auf beiden steht [Ink]. [Danger] nur für Fehler, Löschen, Blackout.
 */
object Palette {
    val Bg = Color(0xFF08080A)
    val Panel = Color(0xFF08080A)
    val Strip = Color(0xFF1A1A1E)
    val Hover = Color(0xFF26262C)
    val Raised = Color(0xFF34343C)
    val Inset = Color(0xFF131316)
    val Line = Color(0xFF232329)
    val LineStrong = Color(0xFF55555F)
    val TextHi = Color(0xFFF7F7FA)
    val TextMid = Color(0xFFB9B9C4)
    /** Kleinste Stufe, hält auf Panel, Strip und Hover mindestens 4,5:1. */
    val TextLo = Color(0xFF8E8E9A)
    /** Schrift auf hellen und farbigen Flächen. */
    val Ink = Color(0xFF08080A)
    val Level = Color(0xFFFFDCA3)
    val Mixed = Color(0xFFB79CFF)
    val Danger = Color(0xFFFF4D4D)
    val Brand = Color(0xFF38B6FF)
    val Ok = Color(0xFF34D17F)
    val Warn = Color(0xFFFFA63D)
    val Select = Brand

    /** Farbe eines Attributs auf Fadern, Knobs und in der Tabelle. */
    fun attribute(name: String): Color = when (name) {
        "Dimmer" -> Level
        "Red" -> Color(0xFFFF4A57)
        "Green" -> Color(0xFF2BDD7E)
        "Blue" -> Color(0xFF4C82FF)
        "White" -> TextHi
        "Amber" -> Color(0xFFFFB020)
        "UV" -> Color(0xFF9D6BFF)
        else -> Brand
    }
}

/** Kleine Bedienelemente. */
val Edge = RoundedCornerShape(10.dp)

/** Flächen, die leuchten oder etwas umschließen: Fixture-Felder, Tasten, Menüs. */
val Tile = RoundedCornerShape(16.dp)
