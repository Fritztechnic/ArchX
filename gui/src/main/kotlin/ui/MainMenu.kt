package archx.gui.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import archx.gui.guilink.MasterEvent
import archx.gui.panel.DMX_SIZE
import archx.gui.panel.patchConflicts
import archx.gui.panel.slot
import archx.gui.ui.components.Glyph
import archx.gui.ui.components.Icon
import archx.gui.ui.components.KeyCap
import archx.gui.ui.components.PanelFrame
import archx.gui.ui.components.Segmented
import archx.gui.ui.components.card
import archx.gui.ui.components.focusRing
import archx.gui.ui.components.hoverFill
import archx.gui.ui.modules.ModuleContext
import archx.gui.ui.theme.InnerShape
import archx.gui.ui.theme.Palette

/** Seiten des Menüs hinter dem Logo: alles, was man einrichtet und nicht während der Show bedient. */
enum class MenuPage(val label: String, val glyph: Glyph) {
    SHOW("Show", Glyph.Folder),
    PATCH("Patch", Glyph.Plug),
    OUTPUT("DMX-Ausgabe", Glyph.Bolt),
    CONTROL("MIDI und OSC", Glyph.Fader),
    VIEWS("Ansichten", Glyph.Layout),
    SETTINGS("Einstellungen", Glyph.Gear),
    STATUS("Status", Glyph.Bulb),
    KEYS("Tastenkürzel", Glyph.Help),
}

/** Menü statt der Arbeitsfläche. Die Kopfzeile bleibt darüber stehen, damit Grand Master und Blackout erreichbar sind. */
@Composable
fun MainMenu(page: MenuPage, onPage: (MenuPage) -> Unit, onClose: () -> Unit, modifier: Modifier = Modifier, content: @Composable (MenuPage) -> Unit) {
    BoxWithConstraints(modifier.fillMaxSize()) {
        val rail = if (maxWidth < 900.dp) 176.dp else 212.dp
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.width(rail).fillMaxHeight().card().padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (p in MenuPage.entries) RailRow(p.label, p.glyph, p == page, Role.Tab) { onPage(p) }
                }
                RailRow("Schließen", Glyph.ChevronLeft, false, Role.Button, spoken = "Menü schließen", onClick = onClose)
            }
            Box(Modifier.weight(1f).fillMaxHeight()) { content(page) }
        }
    }
}

@Composable
private fun RailRow(label: String, glyph: Glyph, on: Boolean, role: Role, spoken: String = label, onClick: () -> Unit) {
    val ink = if (on) Palette.TextHi else Palette.TextMid
    Row(
        Modifier.fillMaxWidth().height(44.dp).focusRing(InnerShape).clip(InnerShape).hoverFill(if (on) Palette.Raised else Color.Transparent, if (on) Palette.Raised else Palette.Hover)
            .semantics { selected = on; contentDescription = spoken }.clickable(role = role, onClick = onClick).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(glyph, ink, size = 15.dp)
        Text(label, color = ink, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Seite mit Rollbalken und begrenzter Zeilenbreite. */
@Composable
fun MenuSheet(title: String, subtitle: String? = null, width: Dp = 660.dp, content: @Composable ColumnScope.() -> Unit) = PanelFrame(title, subtitle = subtitle) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 14.dp, end = 14.dp, bottom = 18.dp)) {
        Column(Modifier.widthIn(max = width).fillMaxWidth(), content = content)
    }
}

@Composable
fun SheetTitle(text: String, note: String? = null) {
    Text(text, color = Palette.TextHi, fontSize = 14.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 20.dp, bottom = if (note == null) 8.dp else 0.dp))
    if (note != null) Text(note, color = Palette.TextLo, fontSize = 13.sp, modifier = Modifier.padding(top = 2.dp, bottom = 10.dp))
}

@Composable
fun SettingsPage(s: Settings) = MenuSheet(MenuPage.SETTINGS.label, "Gelten auf diesem Rechner für alle Shows") {
    fun seconds(f: Float) = if (f == 0f) "Sofort" else "${f.toInt()} s"
    SheetTitle("Oberfläche")
    Setting("Größe", "Größer hilft auf Touchscreens und aus der Entfernung.", Settings.SCALES.map { it to "${Math.round(it * 100)} %" }, s.scale) { s.scale = it }
    Setting("Regler rechts", "Automatisch blendet sie in schmalen Fenstern aus.", Showing.entries.map { it to it.label }, s.belts) { s.belts = it }
    Setting("Große Playback-Fader", "Automatisch blendet sie in niedrigen Fenstern aus.", Showing.entries.map { it to it.label }, s.faders) { s.faders = it }
    Setting("Bühnenlicht im Hintergrund", "Der Hintergrund nimmt schwach die Farbe der Lampen an.", OnOff, s.glow) { s.glow = it }
    SheetTitle("Cues")
    Setting("Überblendzeit neuer Cues", "Schon aufgenommene Cues behalten ihre Zeit.", Settings.FADES.map { it to seconds(it) }, s.fade) { s.fade = it }
    Setting("Leertaste startet Go", "Ausschalten, wenn sie versehentlich gedrückt werden könnte.", OnOff, s.spaceGo) { s.spaceGo = it }
}

private val OnOff = listOf(true to "An", false to "Aus")

@Composable
internal fun <T> Setting(name: String, note: String, options: List<Pair<T, String>>, value: T, onChange: (T) -> Unit) =
    SettingRow(name, note) { Segmented(options, value, onChange, Modifier.semantics { contentDescription = name }) }

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SettingRow(name: String, note: String, control: @Composable () -> Unit) {
    // in schmalen Fenstern rutscht die Auswahl unter den Text
    FlowRow(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.widthIn(min = 230.dp).weight(1f)) {
            Text(name, color = Palette.TextHi, fontSize = 14.sp)
            Text(note, color = Palette.TextLo, fontSize = 13.sp, modifier = Modifier.padding(top = 2.dp))
        }
        control()
    }
}

/** Was gerade verbunden ist und wie voll die Universes sind. Nur zum Ansehen. */
@Composable
fun StatusPage(ctx: ModuleContext, demo: Boolean, output: MasterEvent.OutputState? = null) = MenuSheet(MenuPage.STATUS.label) {
    val fixtures = ctx.fixtures
    val clashes = patchConflicts(fixtures).size
    SheetTitle("Verbindung")
    Fact("Master", if (demo) "Demo, ohne Master" else if (ctx.connected) "Verbunden" else "Getrennt", if (demo) Palette.TextMid else if (ctx.connected) Palette.Ok else Palette.Danger)
    output?.let { o ->
        val fine = o.connected && !o.failing
        Fact("DMX-Ausgabe", if (!o.connected) "Läuft nicht" else if (o.failing) "Das Netzwerk nimmt nichts an" else o.settings?.let(::outputTitle) ?: "Verbunden", if (fine) Palette.Ok else Palette.Danger)
    }
    Fact("MIDI-Eingang", ctx.control.midiName ?: "Aus")
    Fact("OSC", ctx.control.oscPort?.let { p -> "Port $p, " + (ctx.control.oscPeer?.let { "auch von $it" } ?: "nur dieser Rechner") } ?: "Aus")
    SheetTitle("DMX")
    val used = fixtures.mapNotNull { it.slot() }.groupBy { it.universe }.toSortedMap()
    for ((u, slots) in used) Fact("Universe $u", "${slots.flatMap { it.first..minOf(it.last, DMX_SIZE) }.distinct().size} von $DMX_SIZE Kanälen belegt")
    if (used.isEmpty()) Text("Noch keine Fixtures gepatcht.", color = Palette.TextMid, fontSize = 13.sp)
    if (clashes > 0) Fact("Überlappungen", "$clashes Fixtures", Palette.Danger)
}

@Composable
private fun Fact(name: String, value: String, color: Color = Palette.TextHi) {
    Row(Modifier.fillMaxWidth().height(34.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(name, color = Palette.TextMid, fontSize = 13.sp, maxLines = 1, modifier = Modifier.width(150.dp))
        Text(value, color = color, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

private val keys = listOf(
    "Auswahl" to listOf("Dazu oder heraus" to "Klick", "Bereich dazu" to "Shift+Klick", "Alle" to "Strg+A", "Vorige, nächste" to "Alt+Pfeil links, rechts", "Als Gruppe speichern" to "Strg+G", "Auswahl aufheben" to "Esc"),
    "Befehle, danach Enter" to listOf("Fixtures wählen" to "1 thru 10 - 8", "Gruppe wählen" to "group 2", "Dimmer setzen" to "@ 50", "Dimmer ändern" to "@ + 10", "Über die Auswahl verteilen" to "@ 0 thru 100", "Alles im Programmer" to ".", "Auswahl umkehren" to "/", "Cue starten" to "cue 3", "Cue aufnehmen" to "record cue 2.5", "Cuelist starten, beenden" to "go 2, release 2", "Kopieren, verschieben" to "copy cue 1 @ 5, move group 2 @ 7", "Makro starten" to "macro 1", "Master und Tempo" to "grand 80, bpm 128"),
    "Werte" to listOf("Befehlszeile" to "Ziffer tippen, Strg+K", "Fein regeln" to "Shift+Ziehen", "Genau eingeben" to "Klick auf die Zahl", "Zurück, wieder vor" to "Strg+Z, Strg+Y"),
    "Cuelists" to listOf("Go für die gewählte Liste" to "Leertaste", "Cues kopieren, ausschneiden" to "Strg+C, Strg+X", "Hinter dem gewählten einfügen" to "Strg+V"),
    "Tabellen" to listOf("Zellen wählen" to "Ziehen, Shift+Pfeile", "Für alle gewählten eingeben" to "Tippen, Enter", "Wert freigeben" to "Entf"),
    "Ansichten" to listOf("Wechseln" to "F1 – F12", "Leiste ein- und ausblenden" to "Strg+B", "Menü öffnen, schließen" to "Strg+M"),
)

@Composable
fun KeysPage() = MenuSheet("Tastenkürzel und Befehle", width = 860.dp) {
    BoxWithConstraints {
        val groups: @Composable (List<Pair<String, List<Pair<String, String>>>>) -> Unit = { list ->
            for ((title, rows) in list) {
                Text(title, color = Palette.TextLo, fontSize = 12.sp, modifier = Modifier.padding(top = 14.dp, bottom = 4.dp))
                for ((what, key) in rows) Row(Modifier.fillMaxWidth().height(28.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(what, color = Palette.TextHi, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    KeyCap(key)
                }
            }
        }
        if (maxWidth < 620.dp) Column { groups(keys) }
        else Row(horizontalArrangement = Arrangement.spacedBy(40.dp)) { for (half in listOf(keys.take(2), keys.drop(2))) Column(Modifier.weight(1f)) { groups(half) } }
    }
}
