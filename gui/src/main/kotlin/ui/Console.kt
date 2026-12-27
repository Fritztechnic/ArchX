package archx.gui.ui

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.awt.awtEventOrNull
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import archx.gui.panel.CommandParser
import archx.gui.panel.CommandResult
import archx.gui.panel.Cue
import archx.gui.panel.Cuelist
import archx.gui.panel.FixtureGroup
import archx.gui.panel.GrandMaster
import archx.gui.panel.ParamGroup
import archx.gui.panel.Preset
import archx.gui.panel.Programmer
import archx.gui.panel.cueNumber
import archx.gui.panel.slot
import archx.gui.ui.modules.ModuleContext
import archx.gui.ui.modules.recordCue

/** Vorgewählte Funktion: erst die Taste, dann der Platz, auf den sie wirken soll. */
enum class Verb(val label: String, val hint: String) {
    RECORD("Record", "Tippe auf einen Platz, um ihn zu belegen"),
    DELETE("Löschen", "Tippe auf eine Gruppe, ein Preset oder eine Cuelist"),
}

/** Bedienzustand, den alle Felder teilen: vorgewählte Funktion, Parametergruppe und Befehlszeile. */
class ConsoleState {
    var verb by mutableStateOf<Verb?>(null)

    /** Belts und Presets zeigen immer dieselbe Parametergruppe. */
    var param by mutableStateOf(ParamGroup.INTENSITY)

    /** Gruppe, deren Name gerade geändert wird. Pool und Playback-Leiste teilen sich das Fenster. */
    var renameGroup by mutableStateOf<FixtureGroup?>(null)

    var renameCuelist by mutableStateOf<Cuelist?>(null)

    /** Id der gewählten Cuelist. */
    var cuelist by mutableStateOf<Int?>(null)

    /** Die Playback-Leiste zeigt Cuelists oder Gruppen-Master. */
    var groupMasters by mutableStateOf(false)

    /** Gewählte Fixtures hell zeigen. */
    var highlight by mutableStateOf(false)

    /** Regler fächern auf, statt alle gemeinsam zu verschieben. */
    var fan by mutableStateOf(false)

    val commandFocus = FocusRequester()
    var text by mutableStateOf(TextFieldValue(""))
    var feedback by mutableStateOf<CommandResult?>(null)
    private val history = ArrayList<String>()
    private var cursor = -1

    fun arm(v: Verb) { verb = if (verb == v) null else v }

    fun type(s: String) = put(text.text + s)

    fun backspace() = put(text.text.trimEnd().let { t -> if (t.lastOrNull()?.isLetter() == true) t.trimEnd { it.isLetter() } else t.dropLast(1) })

    private fun put(s: String) { text = TextFieldValue(s, TextRange(s.length)); feedback = null }

    fun browse(delta: Int) {
        if (history.isEmpty()) return
        cursor = (if (cursor == -1) history.size else cursor).plus(delta).coerceIn(0, history.size)
        put(history.getOrElse(cursor) { "" })
        if (cursor >= history.size) cursor = -1
    }

    fun run(ctx: ModuleContext) {
        val line = text.text
        if (line.isBlank()) return
        history.remove(line)
        history.add(line)
        cursor = -1
        val res = playbackCommand(line, ctx) ?: ctx.fixtures.associate { ctx.number(it.patchId) to it.patchId }.let { byNumber ->
            // getippt werden Nummern, intern zählen Ids
            fun Set<Int>.numbers() = mapTo(LinkedHashSet()) { ctx.number(it) }
            when (val r = CommandParser.parse(line, byNumber.keys.sorted(), ctx.selection.selected.numbers(), ctx.groups.groups.associate { it.slot to it.ids.numbers() }, ctx.programmer.fixtures.numbers())) {
                is CommandResult.Ok -> r.copy(selection = r.selection?.mapNotNullTo(LinkedHashSet()) { byNumber[it] })
                is CommandResult.Error -> r
            }
        }
        put("")
        feedback = res
        if (res !is CommandResult.Ok) return
        res.selection?.let { ctx.selection.replace(it) }
        val ids = ctx.selection.selected.toList()
        val (level, delta, to) = Triple(res.level, res.delta, res.spreadTo)
        when {
            delta != null -> ctx.programmer.move(ids, GrandMaster.DIMMER, delta)
            level != null && to != null -> ctx.programmer.spread(ids.filter { ctx.has(it, GrandMaster.DIMMER) }, GrandMaster.DIMMER, level, to)
            level != null -> ids.forEach { ctx.programmer.set(it, GrandMaster.DIMMER, level) }
        }
    }
}

private val playbackWords = Regex("""(go|release|rel|cue|record cue|rec cue)(?:\s+(\d+(?:[.,]\d+)?))?""")

/** `go 2`, `release`, `cue 3`, `record cue 2.5`. Null, wenn es kein Playback-Befehl ist. */
private fun playbackCommand(line: String, ctx: ModuleContext): CommandResult? {
    val m = playbackWords.matchEntire(line.trim().lowercase().replace(Regex("\\s+"), " ")) ?: return null
    val number = m.groupValues[2].replace(',', '.').toFloatOrNull()
    fun ok(text: String) = CommandResult.Ok(null, null, text)
    fun error(text: String) = CommandResult.Error(text)
    val word = m.groupValues[1]
    if (word == "release" && number == null || word == "rel" && number == null) { ctx.playback.releaseAll(); return ok("Alle Cuelists beendet") }
    if (word.endsWith(" cue")) return if (recordCue(ctx, ctx.mainList?.slot ?: 1, number)) ok("Cue aufgenommen") else error("Der Programmer ist leer")
    val list = (if (word == "cue" || number == null) ctx.mainList else ctx.cues.lists.firstOrNull { it.slot.toFloat() == number }) ?: return error(if (number == null || word == "cue") "Es gibt noch keine Cuelist" else "Cuelist ${cueNumber(number)} gibt es nicht")
    return when (word) {
        "go" -> { ctx.playback.go(list.id); ok("Go ${list.name}") }
        "cue" -> {
            val cue = list.cues.firstOrNull { it.number == number } ?: return error(if (number == null) "Nach \"cue\" fehlt eine Nummer" else "Cue ${cueNumber(number)} gibt es in ${list.name} nicht")
            ctx.playback.goTo(list.id, cue.id); ok("${list.name}: ${cue.name}")
        }
        else -> { ctx.playback.release(list.id); ok("${list.name} beendet") }
    }
}

/** Clear in Stufen: erst die Vorwahl, dann die Auswahl, dann die Werte im Programmer. */
fun clearStep(ctx: ModuleContext) {
    when {
        ctx.console.verb != null -> ctx.console.verb = null
        ctx.selection.selected.isNotEmpty() -> ctx.selection.clear()
        ctx.programmer.size > 0 -> {
            val undo = ctx.programmer.clear()
            ctx.toasts.show("Programmer geleert", action = "Rückgängig", onAction = undo)
        }
    }
}

/** Getipptes Zeichen, sonst null. Compose meldet es getrennt vom Tastendruck. */
fun KeyEvent.typedChar(): Char? {
    val e = awtEventOrNull ?: return null
    return e.keyChar.takeIf { e.id == java.awt.event.KeyEvent.KEY_TYPED && !it.isISOControl() && it != java.awt.event.KeyEvent.CHAR_UNDEFINED }
}
