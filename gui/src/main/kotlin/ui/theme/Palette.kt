package archx.gui.ui.theme

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup

/**
 * Alle Farben an einer Stelle. Die Oberfläche selbst ist grau, Farbe gehört dem Licht:
 * bunt sind nur Kanalwerte, Lampenfarben und Zustände ([Ok], [Warn], [Danger]).
 * Karten und Bedienelemente sind durchscheinendes Weiß, damit der Hintergrund durchkommt.
 */
object Palette {
    val Bg = Color(0xFF070808)

    /** Kartenfläche. */
    val Panel = Color(0xD91A1B1B)

    /** Deckende Fläche für Menüs und Dialoge. */
    val Popup = Color(0xFF1C1D1D)

    val Inset = Color(0x0DFFFFFF)
    val Strip = Color(0x17FFFFFF)
    val Hover = Color(0x24FFFFFF)
    val Raised = Color(0x2EFFFFFF)
    val Line = Color(0x14FFFFFF)
    val LineStrong = Color(0x40FFFFFF)

    /** Deckende Faderbahn, damit sich Farben sauber daraus mischen lassen. */
    val Track = Color(0xFF252626)

    val TextHi = Color(0xFFF4F4F4)
    val TextMid = Color(0xFFBDBDBD)

    /** Kleinste Stufe, hält auf Karten und Eingabefeldern mindestens 4,5:1. */
    val TextLo = Color(0xFF9B9C9C)

    /** Helle Fläche für Haupttasten, Auswahl und aktive Tasten, darauf steht [Ink]. */
    val Primary = Color(0xFFE3E4E4)
    val Ink = Color(0xFF111212)

    val Brand = Primary
    val Select = Primary
    val Level = Primary
    /** Unterschiedliche Werte in der Auswahl, die Anzeige ist nur der Mittelwert. */
    val Mixed = Color(0xFF8C8D8D)
    val Danger = Color(0xFFF0645C)
    val Ok = Color(0xFF62C98D)
    val Warn = Color(0xFFE9B04E)

    /** Farbe eines Attributs auf Fadern, Reglern und in der Tabelle. */
    fun attribute(name: String): Color = when (name) {
        "Red" -> Color(0xFFEC665F)
        "Green" -> Color(0xFF5FCB8C)
        "Blue" -> Color(0xFF6E95F5)
        "Amber" -> Color(0xFFEBB153)
        "UV" -> Color(0xFFA48CF0)
        else -> Primary
    }
}

/** Karten, Menüs, Dialoge. */
val CardShape = RoundedCornerShape(22.dp)

/** Flächen in einer Karte: Tasten, Fixture-Felder, Vorlagen. */
val InnerShape = RoundedCornerShape(14.dp)

/** Tasten, Eingaben, Navigationszeilen. */
val ControlShape = CircleShape
