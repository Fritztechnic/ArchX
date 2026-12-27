package archx.gui.panel

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop

/** Alles, was zu einer Show gehört und nicht vom Master kommt. */
data class ShowData(val groups: List<FixtureGroup>, val presets: List<Preset>, val lists: List<Cuelist>, val bpm: Int)

/**
 * Textformat, eine Zeile je Eintrag, Felder durch Tab getrennt. Namen sind URL-kodiert, damit jedes Zeichen geht.
 * Unlesbare Zeilen werden übersprungen, eine fremde oder neuere Datei wird ganz abgelehnt.
 */
object ShowCodec {
    private const val HEAD = "archx-gui-show"
    private const val VERSION = 1

    private fun String.esc() = URLEncoder.encode(this, Charsets.UTF_8)
    private fun String.raw() = URLDecoder.decode(this, Charsets.UTF_8)

    fun encode(d: ShowData): String = buildString {
        fun row(vararg f: Any?) { append(f.joinToString("\t") { it?.toString().orEmpty() }).append('\n') }
        row(HEAD, VERSION)
        row("bpm", d.bpm)
        for (g in d.groups) row("group", g.slot, g.name.esc(), (g.ids + g.missing).joinToString(","))
        for (p in d.presets) row("preset", p.group.name, p.slot, p.name.esc(), values(p.values), p.own.entries.joinToString("|") { "${it.key}:${values(it.value)}" })
        for (l in d.lists) {
            row("list", l.slot, l.name.esc(), l.loop)
            for (c in l.cues) row("cue", c.number, c.name.esc(), c.fade, c.delay, c.auto, c.looks.entries.joinToString("|") { (k, v) ->
                "${k.first}:${k.second.esc()}:${v.value}" + (v.fx?.let { ":${it.wave.name}:${it.size}:${it.beats}:${it.phase}" } ?: "")
            })
        }
    }

    private fun values(m: Map<String, Float>) = m.entries.joinToString(",") { "${it.key.esc()}=${it.value}" }
    private fun values(s: String) = s.split(',').filter { it.isNotEmpty() }.associate { it.substringBefore('=').raw() to it.substringAfter('=').unit() }
    private fun String.unit() = toFloat().also { require(it in 0f..1f) }
    private fun String.seconds() = toFloat().also { require(it.isFinite() && it >= 0f) }

    fun decode(text: String): ShowData? {
        val lines = text.lines()
        val head = lines.first().split('\t')
        if (head[0] != HEAD || (head.getOrNull(1)?.toIntOrNull() ?: Int.MAX_VALUE) > VERSION) return null
        val groups = ArrayList<FixtureGroup>()
        val presets = ArrayList<Preset>()
        val lists = ArrayList<Cuelist>()
        var bpm = 120
        for (line in lines.drop(1)) runCatching {
            val f = line.split('\t')
            when (f[0]) {
                "bpm" -> bpm = f[1].toInt().coerceIn(20, 300)
                "group" -> groups += FixtureGroup(f[2].raw(), f[3].split(',').filter { it.isNotEmpty() }.mapTo(LinkedHashSet()) { it.toInt() }, f[1].toInt())
                "preset" -> presets += Preset(ParamGroup.valueOf(f[1]), f[2].toInt(), f[3].raw(), values(f[4]), f[5].split('|').filter { it.isNotEmpty() }.associate { it.substringBefore(':').toInt() to values(it.substringAfter(':')) })
                "list" -> lists += Cuelist(0, f[1].toInt(), f[2].raw(), emptyList(), f[3].toBoolean())
                "cue" -> {
                    val looks = f[6].split('|').filter { it.isNotEmpty() }.associate { e ->
                        val p = e.split(':')
                        (p[0].toInt() to p[1].raw()) to Look(p[2].unit(), if (p.size < 7) null else Fx(Wave.valueOf(p[3]), p[4].unit(), p[5].toFloat().also { require(it > 0f) }, p[6].toFloat()))
                    }
                    val cue = Cue(0, f[1].toFloat(), f[2].raw(), looks, f[3].seconds(), f[4].seconds(), f[5].ifEmpty { null }?.seconds())
                    lists[lists.lastIndex] = lists.last().let { it.copy(cues = it.cues + cue) }
                }
            }
        }
        return ShowData(groups, presets, lists, bpm)
    }
}

/**
 * Shows als Dateien in [dir], eine davon ist offen und wird laufend gesichert. Ohne [dir] bleibt alles im Speicher.
 */
class ShowStore(private val dir: File?, private val groups: GroupStore, private val presets: PresetStore, private val cues: CueStore, private val engine: PlaybackEngine) {
    var name by mutableStateOf(DEFAULT)
        private set

    /** Letzter Fehler beim Schreiben oder Lesen, für die Anzeige. */
    var problem by mutableStateOf<String?>(null)
        private set

    private val last get() = File(dir, "last.txt")
    private var written: String? = null

    init {
        if (dir != null) {
            val wanted = runCatching { last.readText().trim() }.getOrNull()?.takeIf { nameError(it) == null } ?: DEFAULT
            // lässt sich die Datei nicht lesen, bleibt sie unangetastet und es geht unter anderem Namen weiter
            if (file(wanted).isFile && load(wanted) != null) name = free("Neue Show")
        }
    }

    fun names(): List<String> = dir?.listFiles { f -> f.name.endsWith(EXT) }.orEmpty().map { it.name.removeSuffix(EXT) }.sortedBy { it.lowercase() }

    fun encoded(): String = ShowCodec.encode(ShowData(groups.groups.toList(), presets.presets.toList(), cues.lists.toList(), engine.bpm))

    fun save() {
        val d = dir ?: return
        val text = encoded()
        if (text == written) return
        runCatching {
            d.mkdirs()
            write(file(name), text)
            write(last, name)
        }.onSuccess { written = text; problem = null }.onFailure { problem = "Show konnte nicht gespeichert werden: ${it.message}" }
    }

    /** Null bei Erfolg, sonst der Grund. */
    fun open(wanted: String): String? { save(); return load(wanted) }

    private fun load(wanted: String): String? {
        val text = runCatching { file(wanted).readText() }.getOrNull() ?: return "„$wanted“ ließ sich nicht lesen"
        val d = ShowCodec.decode(text) ?: return "„$wanted“ ist keine lesbare Show dieser Version"
        apply(d)
        name = wanted
        written = null
        save()
        return null
    }

    /** Leere Show anfangen. */
    fun create(wanted: String): String? {
        val n = wanted.trim()
        check(n)?.let { return it }
        save()
        apply(ShowData(emptyList(), PresetStore.defaults(), emptyList(), 120))
        name = n; written = null
        save()
        return null
    }

    /** Aktuellen Stand unter neuem Namen weiterführen, die alte Datei bleibt. */
    fun saveAs(wanted: String): String? {
        val n = wanted.trim()
        check(n)?.let { return it }
        save()
        name = n; written = null
        save()
        return null
    }

    private fun check(n: String) = nameError(n) ?: if (names().any { it.equals(n, true) }) "Name gibt es schon" else null

    private fun apply(d: ShowData) {
        engine.stop()
        groups.groups.clear(); groups.groups += d.groups
        presets.presets.clear(); presets.presets += d.presets
        cues.replace(d.lists)
        engine.changeBpm(d.bpm)
    }

    private fun free(wanted: String) = generateSequence(1) { it + 1 }.map { if (it == 1) wanted else "$wanted $it" }.first { !file(it).exists() }

    private fun file(n: String) = File(dir, n + EXT)

    private fun write(f: File, text: String) {
        val tmp = File(f.parentFile, f.name + ".tmp")
        tmp.writeText(text)
        Files.move(tmp.toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }

    companion object {
        const val DEFAULT = "Meine Show"
        private const val EXT = ".archx-gui"

        fun nameError(n: String): String? = when {
            n.isBlank() -> "Name fehlt"
            n.length > 40 -> "Höchstens 40 Zeichen"
            n.startsWith(".") || n.any { !it.isLetterOrDigit() && it !in " -_.()" } -> "Nur Buchstaben, Ziffern, Leerzeichen und - _ . ( )"
            else -> null
        }

        fun defaultDir(demo: Boolean): File {
            val base = System.getenv("XDG_CONFIG_HOME")?.takeIf { it.isNotBlank() } ?: (System.getProperty("user.home") + "/.config")
            return File(base, if (demo) "archx/gui-shows-demo" else "archx/gui-shows")
        }
    }
}
