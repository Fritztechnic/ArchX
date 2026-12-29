package archx.gui.ui

import androidx.compose.runtime.mutableStateOf
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import archx.gui.guilink.ShowAction
import archx.gui.panel.MasterDesk
import archx.gui.panel.ShowStore
import archx.gui.ui.components.FormDialog
import archx.gui.ui.components.FormField
import archx.gui.ui.components.Glyph
import archx.gui.ui.components.IconButton
import archx.gui.ui.components.Modal
import archx.gui.ui.components.WideButton
import archx.gui.ui.components.focusRing
import archx.gui.ui.components.hoverFill
import archx.gui.ui.theme.InnerShape
import archx.gui.ui.theme.Palette

/** Shows öffnen, neu anfangen und unter anderem Namen weiterführen. Gesichert wird von selbst. */
@Composable
fun ShowDialog(shows: ShowStore, onClose: () -> Unit) {
    var naming by remember { mutableStateOf<Boolean?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    naming?.let { copy ->
        FormDialog(if (copy) "Show speichern unter" else "Neue Show", listOf(FormField("Name", if (copy) "${shows.name} Kopie" else "")), if (copy) "Speichern" else "Anlegen", { naming = null }, onOk = { v ->
            (if (copy) shows.saveAs(v[0]) else shows.create(v[0])).also { if (it == null) onClose() }
        })
        return
    }
    Modal(onClose, 440.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Show", color = Palette.TextHi, fontSize = 17.sp, fontWeight = FontWeight.Medium)
                Text("Gruppen, Presets und Cuelists werden laufend gesichert. Der Patch gehört nicht dazu.", color = Palette.TextLo, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
            }
            IconButton(Glyph.Close, "Schließen", onClose, filled = true)
        }
        Spacer(Modifier.height(16.dp))
        Names((shows.names() + shows.name).distinct(), shows.name) { n -> if (n == shows.name) onClose() else { error = shows.open(n); if (error == null) onClose() } }
        error?.let { Text(it, color = Palette.Danger, fontSize = 13.sp, modifier = Modifier.padding(top = 12.dp)) }
        Spacer(Modifier.height(16.dp))
        WideButton("Speichern unter …", { naming = true }, primary = true)
        Spacer(Modifier.height(8.dp))
        WideButton("Neue Show …", { naming = false })
    }
}

/** Die Shows liegen beim Master: speichern, eine andere öffnen, neu anfangen, oder eine nur in der GUI gebaute übernehmen. */
@Composable
fun MasterShowDialog(shows: ShowStore, desk: MasterDesk, onClose: () -> Unit) {
    var error by remember { mutableStateOf<String?>(null) }
    var naming by remember { mutableStateOf<ShowAction?>(null) }
    /** Würde ungespeicherte Änderungen verwerfen, also erst fragen. */
    var asking by remember { mutableStateOf<Pair<ShowAction, String>?>(null) }
    val local = remember { shows.names() }
    LaunchedEffect(Unit) { desk.askShows() }
    val folder = desk.folder

    fun change(action: ShowAction, name: String, saveFirst: Boolean = false) = desk.change(action, name, saveFirst) { problem ->
        naming = null; asking = null; error = problem
        if (problem == null) onClose()
    }
    fun leaveFor(action: ShowAction, name: String) { if (folder?.unsaved == true) { naming = null; asking = action to name } else change(action, name) }

    naming?.let { action ->
        val copy = action == ShowAction.SAVE_AS
        FormDialog(if (copy) "Show speichern unter" else "Neue Show", listOf(FormField("Name", if (copy) "${shows.name.take(34)} Kopie" else "")), if (copy) "Speichern" else "Anlegen", { naming = null }, onOk = { v ->
            val name = v[0].trim()
            ShowStore.nameError(name) ?: (if (folder?.names.orEmpty().any { it.equals(name, true) }) "Name gibt es schon" else null)
                ?: run { if (copy) change(action, name) else leaveFor(action, name); null }
        })
        return
    }
    asking?.let { (action, name) ->
        Modal({ asking = null }, 440.dp) {
            Text("Änderungen speichern?", color = Palette.TextHi, fontSize = 17.sp, fontWeight = FontWeight.Medium)
            Text(
                if (desk.canSave) "„${shows.name}“ hat Änderungen, die noch nicht in der Showdatei stehen." else "„${shows.name}“ hat noch keine Showdatei. Ohne „Speichern unter“ sind die Änderungen weg.",
                color = Palette.TextLo, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp),
            )
            Spacer(Modifier.height(18.dp))
            if (desk.canSave) WideButton("Speichern und weiter", { change(action, name, saveFirst = true) }, primary = true)
            else WideButton("Speichern unter …", { asking = null; naming = ShowAction.SAVE_AS }, primary = true)
            Spacer(Modifier.height(8.dp))
            WideButton("Ohne Speichern weiter", { change(action, name) })
            Spacer(Modifier.height(8.dp))
            WideButton("Abbrechen", { asking = null })
        }
        return
    }
    Modal(onClose, 440.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(shows.name, color = Palette.TextHi, fontSize = 17.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    when {
                        !desk.canSave && folder?.available == true -> "Diese Show hat noch keine Datei. Mit „Speichern unter“ bekommt sie eine."
                        !desk.canSave -> "Der Master läuft ohne Showdatei. Was du änderst, ist weg, sobald er beendet wird."
                        folder?.unsaved == true -> "Es gibt Änderungen, die noch nicht in der Showdatei stehen."
                        folder != null -> "Alles gespeichert."
                        else -> "In die Showdatei kommt sie mit Speichern (Strg+S)."
                    },
                    color = Palette.TextLo, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp),
                )
            }
            IconButton(Glyph.Close, "Schließen", onClose, filled = true)
        }
        Spacer(Modifier.height(16.dp))
        if (desk.canSave || folder?.available != true) WideButton("Speichern", { error = desk.save(); if (error == null) onClose() }, primary = true)
        if (folder?.available == true) {
            if (desk.canSave) Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                WideButton("Speichern unter …", { error = null; naming = ShowAction.SAVE_AS }, Modifier.weight(1f), primary = !desk.canSave)
                WideButton("Neue Show …", { error = null; naming = ShowAction.NEW }, Modifier.weight(1f))
            }
            if (folder.names.isNotEmpty()) {
                Section("Öffnen", "Grand Master und Blackout bleiben, laufende Cuelists enden.")
                Names(folder.names, folder.current) { n -> if (n == folder.current) onClose() else leaveFor(ShowAction.OPEN, n) }
            }
        }
        if (local.isNotEmpty()) {
            Section("Aus der GUI übernehmen", "Ersetzt Cuelists, Gruppen und Presets, der Patch bleibt. Strg+Z nimmt es zurück.")
            Names(local, null) { n -> error = shows.bring(n); if (error == null) onClose() }
        }
        error?.let { Text(it, color = Palette.Danger, fontSize = 13.sp, modifier = Modifier.padding(top = 12.dp)) }
    }
}

@Composable
private fun Section(title: String, note: String) {
    Text(title, color = Palette.TextHi, fontSize = 14.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 20.dp))
    Text(note, color = Palette.TextLo, fontSize = 13.sp, modifier = Modifier.padding(top = 2.dp, bottom = 10.dp))
}

@Composable
private fun Names(names: List<String>, current: String?, onPick: (String) -> Unit) {
    Column(Modifier.heightIn(max = 220.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (n in names) {
            val on = n == current
            Row(
                Modifier.fillMaxWidth().focusRing(InnerShape).clip(InnerShape).hoverFill(if (on) Palette.Strip else Palette.Inset, Palette.Hover).semantics { selected = on }
                    .clickable(role = Role.Button) { onPick(n) }.padding(horizontal = 13.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(n, color = Palette.TextHi, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                if (on) Text("geöffnet", color = Palette.TextLo, fontSize = 12.sp)
            }
        }
    }
}
