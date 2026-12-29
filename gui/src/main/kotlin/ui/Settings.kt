package archx.gui.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File

/** Ob ein Teil der Oberfläche von selbst da ist. [AUTO] richtet sich nach der Fenstergröße. */
enum class Showing(val label: String, val choice: Boolean?) { AUTO("Automatisch", null), ON("Immer", true), OFF("Nie", false) }

/**
 * Einstellungen dieses Rechners. Sie gehören nicht zur Show, deshalb liegen sie wie die eigenen Ansichten
 * in einer Textdatei unter `~/.config/archx`. Ohne [file] gelten sie bis zum Beenden.
 */
class Settings(private val file: File? = null) {
    /** Größe der Oberfläche, 1 ist normal. */
    var scale by mutableStateOf(1f)
    var belts by mutableStateOf(Showing.AUTO)
    var faders by mutableStateOf(Showing.AUTO)

    /** Das Licht der Bühne scheint schwach durch den Hintergrund. */
    var glow by mutableStateOf(true)

    /** Leertaste startet den nächsten Cue. */
    var spaceGo by mutableStateOf(true)

    /** Überblendzeit neuer Cues in Sekunden. */
    var fade by mutableStateOf(2f)

    init { runCatching { file?.takeIf { it.isFile }?.readText() }.getOrNull()?.let(::decode) }

    fun encoded(): String = listOf("scale" to scale, "belts" to belts, "faders" to faders, "glow" to glow, "spaceGo" to spaceGo, "fade" to fade)
        .joinToString("") { (k, v) -> "$k=$v\n" }

    /** Unbekanntes und Unsinn fallen weg, dafür bleibt der Vorgabewert. */
    private fun decode(text: String) {
        val map = text.lines().mapNotNull { l -> l.split('=', limit = 2).takeIf { it.size == 2 }?.let { it[0].trim() to it[1].trim() } }.toMap()
        fun showing(key: String) = Showing.entries.firstOrNull { it.name == map[key] } ?: Showing.AUTO
        map["scale"]?.toFloatOrNull()?.takeIf { it in SCALES }?.let { scale = it }
        belts = showing("belts")
        faders = showing("faders")
        map["glow"]?.toBooleanStrictOrNull()?.let { glow = it }
        map["spaceGo"]?.toBooleanStrictOrNull()?.let { spaceGo = it }
        map["fade"]?.toFloatOrNull()?.takeIf { it in FADES }?.let { fade = it }
    }

    /** Fehlermeldung oder null. */
    fun save(): String? {
        val f = file ?: return null
        return runCatching {
            f.parentFile?.mkdirs()
            val tmp = File(f.parentFile, f.name + ".tmp")
            tmp.writeText(encoded())
            check(tmp.renameTo(f)) { "Umbenennen fehlgeschlagen" }
        }.exceptionOrNull()?.let { "Einstellungen nicht gespeichert: ${it.message}" }
    }

    companion object {
        val SCALES = listOf(0.9f, 1f, 1.15f, 1.3f)
        val FADES = listOf(0f, 1f, 2f, 3f, 5f)

        fun defaultFile(): File = File(WorkspaceStore.defaultFile().parentFile, "gui-settings.txt")
    }
}
