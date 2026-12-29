package archx.gui.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import archx.gui.guilink.MasterEvent
import archx.gui.guilink.NetworkCard
import archx.gui.guilink.OutputProtocol
import archx.gui.guilink.OutputSettings
import archx.gui.panel.MasterDesk
import archx.gui.ui.components.FieldBox
import archx.gui.ui.components.Glyph
import archx.gui.ui.components.Icon
import archx.gui.ui.components.WideButton
import archx.gui.ui.components.focusRing
import archx.gui.ui.components.hoverFill
import archx.gui.ui.theme.InnerShape
import archx.gui.ui.theme.Palette

private const val THIS_COMPUTER = "127.0.0.1"
private const val MAX_PRIORITY = 200

/** Wer das DMX bekommen soll, so wie man es auswählt. */
internal sealed interface Receiver {
    /** Alle Geräte im Netz einer Karte (Art-Net-Broadcast). */
    data class Net(val broadcast: String) : Receiver

    /** sACN an alle, die auf ihr Universe hören. [card] leer = das System wählt die Netzwerkkarte. */
    data class Multicast(val card: String) : Receiver
    data object Device : Receiver
    data object ThisComputer : Receiver
}

internal fun receiverOf(s: OutputSettings, cards: List<NetworkCard>): Receiver = when {
    s.target.isEmpty() -> Receiver.Multicast(s.card)
    s.target == THIS_COMPUTER -> Receiver.ThisComputer
    s.protocol == OutputProtocol.ART_NET && cards.any { it.broadcast == s.target } -> Receiver.Net(s.target)
    else -> Receiver.Device
}

/** Was man auf der Seite eingestellt, aber noch nicht übernommen hat. */
internal data class OutputDraft(val protocol: OutputProtocol, val receiver: Receiver, val device: String, val priority: String) {
    constructor(s: OutputSettings, cards: List<NetworkCard>) : this(
        s.protocol, receiverOf(s, cards), if (receiverOf(s, cards) == Receiver.Device) s.target else "", s.priority.toString(),
    )

    /** Beim Wechsel bleibt gemeint, wer es bekommt: alle Geräte an derselben Karte, ein Gerät oder dieser Rechner. */
    fun with(to: OutputProtocol, cards: List<NetworkCard>): OutputDraft = if (to == protocol) this else copy(
        protocol = to,
        receiver = when (receiver) {
            is Receiver.Net -> Receiver.Multicast(cards.firstOrNull { it.broadcast == receiver.broadcast }?.address.orEmpty())
            is Receiver.Multicast -> (cards.firstOrNull { it.address == receiver.card } ?: cards.firstOrNull())?.let { Receiver.Net(it.broadcast) } ?: Receiver.ThisComputer
            else -> receiver
        },
    )

    val deviceOk get() = isIpv4(device.trim())
    val priorityOk get() = priority.toIntOrNull() in 0..MAX_PRIORITY

    /** Null, solange etwas fehlt oder nicht stimmt. */
    fun settings(): OutputSettings? {
        // Bei Art-Net ist das Feld nicht zu sehen, also darf es auch nicht stören
        val number = priority.toIntOrNull()?.takeIf { it in 0..MAX_PRIORITY } ?: if (protocol == OutputProtocol.ART_NET) 100 else return null
        return when (receiver) {
            is Receiver.Net -> OutputSettings(protocol, receiver.broadcast, "", number)
            is Receiver.Multicast -> OutputSettings(protocol, "", receiver.card, number)
            Receiver.ThisComputer -> OutputSettings(protocol, THIS_COMPUTER, "", number)
            Receiver.Device -> if (deviceOk) OutputSettings(protocol, device.trim(), "", number) else null
        }
    }
}

private val ipv4 = Regex("""((25[0-5]|2[0-4]\d|1\d\d|[1-9]?\d)(\.|$)){4}""")
internal fun isIpv4(text: String) = ipv4.matches(text) && !text.endsWith(".")

private val OutputProtocol.label get() = if (this == OutputProtocol.SACN) "sACN" else "Art-Net"

internal fun outputTitle(s: OutputSettings) = s.protocol.label + when {
    s.target.isEmpty() -> " an alle Empfänger"
    s.target == THIS_COMPUTER -> " nur an diesen Rechner"
    else -> " an ${s.target}"
}

/** Wohin das DMX geht. Umgestellt wird erst mit „Übernehmen“: ein Klick daneben soll keine laufende Show dunkel machen. */
@Composable
fun OutputPage(desk: MasterDesk?) = MenuSheet(MenuPage.OUTPUT.label, "Gilt auf diesem Rechner für alle Shows") {
    val now = desk?.output
    val settings = now?.settings
    when {
        desk == null -> Head("Demo ohne Ausgabe", "Hier rechnet nur die GUI. Mit dem Master stellst du auf dieser Seite ein, wohin das DMX geht.")
        now == null -> Head("Unbekannt", "Der Master hat noch nichts über die DMX-Ausgabe gemeldet.")
        !now.connected -> Head("Die DMX-Ausgabe läuft nicht", "Das Programm dmx_submaster ist nicht erreichbar. Sobald es läuft, verbindet sich der Master von selbst.", bad = true)
        settings == null -> Head("Nur beim Start einstellbar", "Diese Fassung von dmx_submaster nimmt keine Änderungen an.")
        else -> Editor(desk, now, settings)
    }
}

@Composable
private fun Editor(desk: MasterDesk, now: MasterEvent.OutputState, settings: OutputSettings) {
    val cards = now.cards
    var error by remember { mutableStateOf<String?>(null) }
    // Gilt etwas Neues, beginnt man wieder von dort. Eine Karte, die kommt oder geht, wirft nichts Getipptes weg.
    var draft by remember(settings) { mutableStateOf(OutputDraft(settings, cards)) }
    val start = OutputDraft(settings, cards)
    val wanted = draft.settings()
    val changed = wanted != start.settings()
    val waiting = desk.wantedOutput != null

    fun apply() { if (wanted != null && changed && !waiting) error = desk.changeOutput(wanted) }

    Head(
        outputTitle(settings),
        when {
            now.failing -> "Das Netzwerk nimmt gerade nichts an. Steckt das Kabel, ist das WLAN verbunden?"
            settings.target == THIS_COMPUTER -> "Zum Ausprobieren. Lampen im Netzwerk bekommen so nichts."
            settings.target.isEmpty() -> "Jeder Empfänger nimmt sich die Universes, auf die er hört."
            cards.any { it.broadcast == settings.target } -> "Alle Geräte in diesem Netz bekommen alle Universes."
            else -> "Nur dieses eine Ziel bekommt etwas."
        },
        bad = now.failing,
    )
    (error ?: now.error.ifEmpty { null })?.let { Text(it, color = Palette.Danger, fontSize = 13.sp, modifier = Modifier.padding(bottom = 8.dp)) }

    Setting("Protokoll", "Muss zu dem passen, was am Art-Net- oder sACN-Gerät eingestellt ist.", OutputProtocol.entries.map { it to it.label }, draft.protocol) { draft = draft.with(it, cards) }

    SheetTitle("Empfänger")
    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        fun pick(r: Receiver) { draft = draft.copy(receiver = r) }
        if (draft.protocol == OutputProtocol.ART_NET) {
            for ((broadcast, same) in cards.groupBy { it.broadcast }) Receiver.Net(broadcast).let { r ->
                Choice("Alle Geräte an ${same.joinToString { it.name }}", broadcast, draft.receiver == r) { pick(r) }
            }
        } else {
            Choice("Alle Empfänger", "Netzwerkkarte wählt das System", draft.receiver == Receiver.Multicast("")) { pick(Receiver.Multicast("")) }
            for (c in cards) Receiver.Multicast(c.address).let { r -> Choice("Alle Empfänger an ${c.name}", c.address, draft.receiver == r) { pick(r) } }
            // die eingestellte Karte ist gerade weg
            (start.receiver as? Receiver.Multicast)?.takeIf { r -> r.card.isNotEmpty() && cards.none { it.address == r.card } }?.let { r ->
                Choice("Alle Empfänger an ${r.card}", "Karte nicht gefunden", draft.receiver == r) { pick(r) }
            }
        }
        val device = draft.receiver == Receiver.Device
        Choice("Ein Gerät", if (device) "" else "IP-Adresse eingeben", device) { pick(Receiver.Device) }
        if (device) Row(Modifier.padding(start = 40.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            FieldBox(draft.device, { draft = draft.copy(device = it.take(15)) }, Modifier.width(180.dp), focusFirst = draft.device.isEmpty(), placeholder = "192.168.1.50", label = "IP-Adresse", onEnter = ::apply)
            if (draft.device.isNotEmpty() && !draft.deviceOk) Text("Vier Zahlen von 0 bis 255, mit Punkten", color = Palette.TextLo, fontSize = 13.sp)
        }
        Choice("Nur dieser Rechner", "zum Ausprobieren", draft.receiver == Receiver.ThisComputer) { pick(Receiver.ThisComputer) }
    }
    if (draft.protocol == OutputProtocol.SACN) {
        Spacer(Modifier.height(8.dp))
        SettingRow("Priorität", if (draft.priorityOk) "Senden mehrere Pulte dasselbe Universe, gewinnt die höhere Zahl." else "Eine Zahl von 0 bis $MAX_PRIORITY.") {
            FieldBox(draft.priority, { draft = draft.copy(priority = it.take(3)) }, Modifier.width(80.dp), label = "Priorität", onEnter = ::apply)
        }
    }
    Spacer(Modifier.height(18.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        WideButton(if (waiting) "Wird umgestellt …" else "Übernehmen", ::apply, Modifier.weight(1f), primary = true, enabled = wanted != null && changed && !waiting)
        WideButton("Verwerfen", { draft = start; error = null }, Modifier.weight(1f), enabled = draft != start && !waiting)
    }
}

@Composable
private fun Head(title: String, note: String, bad: Boolean = false) {
    Text(title, color = Palette.TextHi, fontSize = 20.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 10.dp))
    Text(note, color = if (bad) Palette.Danger else Palette.TextLo, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp, bottom = 16.dp))
}

@Composable
private fun Choice(title: String, note: String, on: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().focusRing(InnerShape).clip(InnerShape).hoverFill(if (on) Palette.Strip else Palette.Inset, Palette.Hover).semantics { selected = on }
            .clickable(role = Role.RadioButton, onClick = onClick).padding(horizontal = 13.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (on) Icon(Glyph.Check, Palette.TextHi, size = 13.dp) else Spacer(Modifier.size(13.dp))
        Text(title, color = Palette.TextHi, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 14.dp).weight(1f))
        Text(note, color = Palette.TextLo, fontSize = 13.sp, maxLines = 1)
    }
}
