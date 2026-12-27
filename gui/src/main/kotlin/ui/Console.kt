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
import archx.gui.panel.FixtureGroup
import archx.gui.panel.GrandMaster
import archx.gui.panel.ParamGroup
import archx.gui.panel.Preset
import archx.gui.panel.Programmer
import archx.gui.panel.slot
import archx.gui.ui.modules.ModuleContext

/** Vorgewählte Funktion: erst die Taste, dann der Platz, auf den sie wirken soll. */
enum class Verb(val label: String, val hint: String) {
    RECORD("Record", "Tippe auf einen Platz, um ihn zu belegen"),
    DELETE("Löschen", "Tippe auf eine Gruppe oder ein Preset, um es zu löschen"),
}

/** Bedienzustand, den alle Felder teilen: vorgewählte Funktion, Parametergruppe und Befehlszeile. */
class ConsoleState {
    var verb by mutableStateOf<Verb?>(null)

    /** Belts und Presets zeigen immer dieselbe Parametergruppe. */
    var param by mutableStateOf(ParamGroup.INTENSITY)

    /** Gruppe, deren Name gerade geändert wird. Pool und Playback-Leiste teilen sich das Fenster. */
    var renameGroup by mutableStateOf<FixtureGroup?>(null)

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
        val res = ctx.fixtures.associate { ctx.number(it.patchId) to it.patchId }.let { byNumber ->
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
