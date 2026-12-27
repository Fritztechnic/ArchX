package archx.gui.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * Alle Farben an einer Stelle, damit man das Design schnell umbauen kann.
 * Farbe trägt Bedeutung: [Level] = Licht/Intensität, [Select] = ausgewählt, [Brand] = Bedienung und Fokus,
 * [Mixed] = unterschiedliche Werte, [Danger] = nur Fehler, Löschen und Blackout.
 */
object Palette {
    val Bg = Color(0xFF0B0D10)
    val Panel = Color(0xFF12151A)
    val Strip = Color(0xFF1A1E25)
    val Hover = Color(0xFF242A33)
    val Raised = Color(0xFF2A313B)
    val Inset = Color(0xFF0C0E11)
    val Line = Color(0xFF272D37)
    val LineStrong = Color(0xFF465060)
    val TextHi = Color(0xFFECEEF1)
    val TextMid = Color(0xFFA9B2BD)
    /** Kleinste Stufe, hält auf allen Flächen mindestens 4,5:1. */
    val TextLo = Color(0xFF8A94A1)
    val Level = Color(0xFFFFCF87)
    val Mixed = Color(0xFFB79CFF)
    val Danger = Color(0xFFFF5A4D)
    val Brand = Color(0xFF38B6FF)
    val Ok = Color(0xFF3DBE7A)
    val Warn = Color(0xFFF09A3A)
    val Select = Color(0xFF3D8BFD)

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
