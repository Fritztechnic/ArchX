package archx.gui.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.Color

/**
 * Alle Farben an einer Stelle. Vorbild ist ein Pult im dunklen Saal: neutrales Schwarz, das keine Lichtfarbe
 * verfälscht, dazu Schwarz und Cyan aus dem Logo. [Brand] heißt "ausgewählt oder aktiv" und ist dann immer
 * eine volle Fläche mit [Ink] darauf. [Tape] ist der Beschriftungsstreifen, [Danger] nur Fehler, Löschen, Blackout.
 */
object Palette {
    val Bg = Color(0xFF000000)
    val Panel = Color(0xFF151515)
    val Strip = Color(0xFF232322)
    val Hover = Color(0xFF30302E)
    val Raised = Color(0xFF3B3B39)
    val Inset = Color(0xFF090909)
    val Line = Color(0xFF31312F)
    val LineStrong = Color(0xFF62625E)
    val TextHi = Color(0xFFF3F3EF)
    val TextMid = Color(0xFFC2C2BC)
    /** Kleinste Stufe, hält auf Panel, Strip und Hover mindestens 4,5:1. */
    val TextLo = Color(0xFF9C9C96)
    /** Schrift auf farbigen Flächen und auf [Tape]. */
    val Ink = Color(0xFF0A0A0A)
    val Tape = Color(0xFFCFCFC8)
    val Level = Color(0xFFFFCF87)
    val Mixed = Color(0xFFB79CFF)
    val Danger = Color(0xFFFF5A4D)
    val Brand = Color(0xFF38B6FF)
    val Ok = Color(0xFF3DBE7A)
    val Warn = Color(0xFFF09A3A)
    val Select = Brand

    /** Farbe eines Attributs auf Fadern, Knobs und in der Tabelle. */
    fun attribute(name: String): Color = when (name) {
        "Dimmer" -> Level
        "Red" -> Color(0xFFFF6B6B)
        "Green" -> Color(0xFF4CCB7F)
        "Blue" -> Color(0xFF5B8CFF)
        "White" -> TextHi
        "Amber" -> Color(0xFFFFB020)
        "UV" -> Color(0xFF9D6BFF)
        else -> Brand
    }
}

/** Die eine Kantenform für alles. */
val Edge = RoundedCornerShape(1.dp)
