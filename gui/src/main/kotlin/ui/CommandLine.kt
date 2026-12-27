package archx.gui.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import archx.gui.panel.CommandParser
import archx.gui.panel.CommandResult
import archx.gui.ui.components.Glyph
import archx.gui.ui.components.Icon
import archx.gui.ui.components.IconButton
import archx.gui.ui.components.KeyCap
import archx.gui.ui.components.SmallButton
import archx.gui.ui.components.card
import archx.gui.ui.modules.ModuleContext
import archx.gui.ui.modules.putOnFaders
import archx.gui.ui.modules.saveAsGroup
import archx.gui.ui.theme.ControlShape
import archx.gui.ui.theme.Geist
import archx.gui.ui.theme.Palette

/** Fußzeile unter jeder Ansicht: Befehle links, rechts die Auswahl und was man mit ihr tun kann. */
@Composable
fun ActionBar(ctx: ModuleContext, commandFocus: FocusRequester = remember { FocusRequester() }) {
    val sel = ctx.selection.selected
    BoxWithConstraints(Modifier.fillMaxWidth().card(ControlShape).padding(6.dp)) {
        val roomy = maxWidth > 760.dp
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CommandLine(ctx, Modifier.weight(1f), commandFocus)
            if (sel.isEmpty()) {
                if (roomy) Text("Nichts gewählt", color = Palette.TextLo, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 12.dp))
                return@Row
            }
            Text("${sel.size} gewählt", color = Palette.TextHi, fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(start = 8.dp, end = 4.dp))
            if (roomy) {
                SmallButton("Auf Fader legen", { putOnFaders(ctx) })
                SmallButton("Als Gruppe speichern", { saveAsGroup(ctx) })
            }
            IconButton(Glyph.Close, "Auswahl aufheben", { ctx.selection.clear() }, filled = true)
        }
    }
}

/** Kommandozeile, z. B. `1 thru 5 + 8 @ 50`. Pfeil hoch/runter blättert durch die Eingaben. */
@Composable
fun CommandLine(ctx: ModuleContext, modifier: Modifier = Modifier, focus: FocusRequester = remember { FocusRequester() }) {
    var text by remember { mutableStateOf(TextFieldValue("")) }
    var feedback by remember { mutableStateOf<CommandResult?>(null) }
    val history = remember { mutableStateListOf<String>() }
    var cursor by remember { mutableStateOf(-1) }

    fun run() {
        val line = text.text
        if (line.isBlank()) return
        history.remove(line)
        history.add(line)
        cursor = -1
        val res = CommandParser.parse(line, ctx.fixtures.map { it.patchId }, ctx.selection.selected)
        feedback = res
        if (res is CommandResult.Ok) {
            res.selection?.let { ctx.selection.replace(it.sorted()) }
            res.level?.let { lvl ->
                ctx.fixtures
                    .filter { it.patchId in ctx.selection.selected && it.attributes.any { a -> a.name == "Dimmer" } }
                    .forEach { ctx.model.setValueFromUser(it.patchId, "Dimmer", lvl) }
            }
        }
        text = TextFieldValue("")
    }

    fun browse(delta: Int) {
        if (history.isEmpty()) return
        cursor = (if (cursor == -1) history.size else cursor).plus(delta).coerceIn(0, history.size)
        val t = history.getOrElse(cursor) { "" }
        if (cursor >= history.size) cursor = -1
        text = TextFieldValue(t, androidx.compose.ui.text.TextRange(t.length))
    }

    Row(
        modifier.height(34.dp).clip(ControlShape).background(Palette.Strip).padding(horizontal = 15.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(Glyph.ChevronRight, Palette.TextMid, size = 12.dp)
        BasicTextField(
            value = text,
            onValueChange = { text = it },
            singleLine = true,
            textStyle = TextStyle(color = Palette.TextHi, fontSize = 14.sp, fontFamily = Geist),
            cursorBrush = SolidColor(Palette.Brand),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { run() }),
            modifier = Modifier
                .weight(1f)
                .focusRequester(focus)
                .semantics { contentDescription = "Kommandozeile" }
                .onPreviewKeyEvent { e ->
                    if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    // in der leeren Zeile gelten Strg+A und Esc der Auswahl, sonst dem Text
                    if (text.text.isEmpty() && e.key == Key.A && e.isCtrlPressed) { ctx.selection.replace(ctx.fixtures.map { it.patchId }); return@onPreviewKeyEvent true }
                    when (e.key) {
                        Key.Escape -> if (text.text.isEmpty()) false else { text = TextFieldValue(""); true }
                        Key.DirectionUp -> { browse(-1); true }
                        Key.DirectionDown -> { browse(1); true }
                        Key.Enter, Key.NumPadEnter -> { run(); true }
                        else -> false
                    }
                },
            decorationBox = { inner ->
                Box {
                    if (text.text.isEmpty()) Text("Befehl, z. B. 1 thru 5 + 8 @ 50", color = Palette.TextLo, fontSize = 14.sp, fontFamily = Geist)
                    inner()
                }
            },
        )
        if (feedback == null && text.text.isEmpty()) KeyCap("Strg+K")
        when (val f = feedback) {
            is CommandResult.Ok -> { Icon(Glyph.Check, Palette.Ok); Text(f.message, color = Palette.Ok, fontSize = 13.sp, maxLines = 1) }
            is CommandResult.Error -> { Icon(Glyph.Close, Palette.Danger); Text(f.message, color = Palette.Danger, fontSize = 13.sp, maxLines = 1) }
            null -> {}
        }
    }
}
