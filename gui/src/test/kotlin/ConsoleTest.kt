@file:OptIn(androidx.compose.ui.InternalComposeUiApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)

package archx.gui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerKeyboardModifiers
import androidx.compose.ui.unit.Density
import archx.gui.ui.DemoShow
import archx.gui.ui.Workspace
import archx.gui.ui.WorkspaceStore
import archx.gui.ui.modules.Modules
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Bedienung mit simulierter Maus und Tastatur. Ziele werden über ihre Beschriftung gefunden, nicht über feste Koordinaten. */
class ConsoleTest {
    private lateinit var demo: DemoShow.Demo
    private var time = 0L
    private val outDir = System.getenv("ARCHX_RENDER_DIR")?.let { File(it).apply { mkdirs() } }

    private fun ImageComposeScene.frame(n: Int = 3) { repeat(n) { time += 16_000_000; render(time) } }

    private fun ImageComposeScene.shot(name: String) {
        frame(20)
        outDir?.let { File(it, "$name.png").writeBytes(render(time).encodeToData(EncodedImageFormat.PNG)!!.bytes) }
    }

    private fun ImageComposeScene.key(k: Key, ctrl: Boolean = false, shift: Boolean = false, alt: Boolean = false) {
        for (t in listOf(KeyEventType.KeyDown, KeyEventType.KeyUp)) { sendKeyEvent(KeyEvent(k, t, isCtrlPressed = ctrl, isShiftPressed = shift, isAltPressed = alt)); frame() }
    }

    private fun ImageComposeScene.type(text: String) {
        for (c in text) {
            val native = java.awt.event.KeyEvent(java.awt.Label(), java.awt.event.KeyEvent.KEY_TYPED, 0L, 0, java.awt.event.KeyEvent.VK_UNDEFINED, c)
            sendKeyEvent(KeyEvent(Key.Unknown, KeyEventType.Unknown, codePoint = c.code, nativeEvent = native)); frame()
        }
    }

    private fun ImageComposeScene.nodes(): List<SemanticsNode> {
        fun walk(n: SemanticsNode): List<SemanticsNode> = listOf(n) + n.children.flatMap(::walk)
        return semanticsOwners.flatMap { walk(it.unmergedRootSemanticsNode) }
    }

    private fun label(n: SemanticsNode) = n.config.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull() ?: n.config.getOrNull(SemanticsProperties.Text)?.firstOrNull()?.text

    /** Mitte des [nth]-ten Elements mit genau dieser Beschriftung. */
    private fun ImageComposeScene.at(text: String, nth: Int = 0): Offset =
        nodes().filter { label(it) == text }.getOrNull(nth)?.boundsInRoot?.center ?: error("„$text“ ist nicht da: ${nodes().mapNotNull(::label).distinct()}")

    private fun ImageComposeScene.has(text: String) = nodes().any { label(it) == text }

    private fun ImageComposeScene.drag(from: Offset, to: Offset, shift: Boolean = false) {
        val mods = PointerKeyboardModifiers(isShiftPressed = shift)
        val held = PointerButtons(isPrimaryPressed = true)
        sendPointerEvent(PointerEventType.Move, from, keyboardModifiers = mods); frame()
        sendPointerEvent(PointerEventType.Press, from, timeMillis = time / 1_000_000, buttons = held, keyboardModifiers = mods, button = PointerButton.Primary); frame()
        if (from != to) for (i in 1..10) { sendPointerEvent(PointerEventType.Move, from + (to - from) * (i / 10f), timeMillis = time / 1_000_000, buttons = held, keyboardModifiers = mods); frame() }
        sendPointerEvent(PointerEventType.Release, to, timeMillis = time / 1_000_000, buttons = PointerButtons(), keyboardModifiers = mods, button = PointerButton.Primary); frame()
        // weit genug auseinander, dass zwei Klicks kein Doppelklick sind
        time += 450_000_000; frame(2)
    }

    private fun ImageComposeScene.click(p: Offset, shift: Boolean = false) = drag(p, p, shift)
    private fun ImageComposeScene.click(text: String, nth: Int = 0, shift: Boolean = false) = click(at(text, nth), shift)

    private fun value(id: Int, attribute: String = "Dimmer") = demo.model.valueOf(id, attribute) ?: error("$id hat kein $attribute")
    private fun dimmers(vararg ids: Int) = ids.map { (value(it) * 100).roundToInt() }

    private fun scene(view: Int = 0, test: ImageComposeScene.() -> Unit) {
        val store = WorkspaceStore(null, Modules.all.map { it.id }.toSet(), "fixtures")
        val scene = ImageComposeScene(1440, 900, Density(1f)) {
            var version by remember { mutableIntStateOf(0) }
            val d = remember { DemoShow.create { version++ }.also { demo = it } }
            Workspace(d.model, version, store, d.patch, masterFile = null, startView = view, groups = remember { DemoShow.groups(d.model) })
        }
        try { scene.frame(35); scene.test() } finally { scene.close() }
    }

    // Fader

    /** Griff des ersten Dimmers, der auf 50 % steht. */
    private fun faderScene(test: ImageComposeScene.(cap: Offset, travel: Float) -> Unit) = scene(1) {
        demo.model.setValueFromUser(1, "Dimmer", 0.5f)
        frame()
        val b = nodes().first { label(it) == "Dimmer 1 Dimmer" }.boundsInRoot
        test(b.center, b.height - 44)
    }

    @Test fun typedValueIsAppliedAndShortcutsStillWork() = faderScene { cap, _ ->
        click(cap)
        assertEquals(0.5f, value(1), "Klick auf den Griff darf den Wert nicht ändern")
        type("37"); key(Key.Enter)
        assertEquals(0.37f, value(1))
        key(Key.F5); frame(10)
        assertTrue(has("DMX-Belegung"), "F5 öffnet den Patch nicht")
    }

    @Test fun grabbedCapMovesWithoutJump() = faderScene { cap, travel ->
        val from = cap + Offset(0f, 15f)
        drag(from, from - Offset(0f, travel / 10))
        assertEquals(0.6f, value(1), 0.006f)
    }

    @Test fun shiftDragIsFine() = faderScene { cap, travel ->
        drag(cap, cap - Offset(0f, travel / 10), shift = true)
        assertEquals(0.515f, value(1), 0.004f)
    }

    @Test fun clickOnLaneSetsValue() = faderScene { cap, travel ->
        click(cap - Offset(0f, travel / 4))
        assertEquals(0.75f, value(1), 0.006f)
    }

    @Test fun colorAndPositionShareOneView() = scene(3) {
        click("5 LED Par 1"); click("11 Spot 1")
        shot("state-picker")
        assertTrue(has("Farbe, 1 Fixture") && has("Position, 1 Fixture"))
        click("Pan und Tilt")
        assertEquals(0.5f, value(11, "Pan"), 0.02f)
    }

    // Pools, Regler, Presets

    @Test fun poolIsAdditiveAndPresetsWorkOnTheSelection() = scene {
        click("1 Dimmer 1"); click("3 Dimmer 3")
        click("6 50 %")
        assertEquals(listOf(50, 0, 50, 0), dimmers(1, 2, 3, 4))
        click("1 Dimmer 1")
        click("11 100 %")
        assertEquals(listOf(50, 0, 100, 0), dimmers(1, 2, 3, 4))
    }

    @Test fun beltMovesMixedValuesTogether() = scene {
        demo.model.setValueFromUser(5, "Dimmer", 0.2f); demo.model.setValueFromUser(6, "Dimmer", 0.4f)
        demo.model.setValueFromUser(7, "Dimmer", 0.2f); demo.model.setValueFromUser(8, "Dimmer", 0.4f)
        click("2 LED Par")
        shot("state-belts")
        val b = nodes().last { label(it) == "Dimmer" && it.boundsInRoot.height > 100 }.boundsInRoot
        val travel = b.height - 44
        val cap = Offset(b.center.x, b.top + 22 + travel * 0.7f)
        drag(cap, cap - Offset(0f, travel * 0.2f))
        assertEquals(0.4f, value(5), 0.02f); assertEquals(0.6f, value(6), 0.02f)
        click("Farbe", 1)
        shot("state-color")
    }

    @Test fun clearGoesInStepsAndCanBeUndone() = scene {
        click("1 Dimmer 1"); click("11 100 %")
        // neben Clear steht, wie viele Werte im Programmer sind
        click("Clear  1")
        assertEquals(1f, value(1), "erst geht nur die Auswahl")
        click("Clear  1")
        assertEquals(0f, value(1))
        click("Rückgängig")
        assertEquals(1f, value(1))
    }

    @Test fun recordThenSlotStoresGroupsAndPresets() = scene {
        click("9 Wash 1"); click("1 Dimmer 1")
        click("Record")
        shot("state-record")
        click("Platz 7, frei")
        assertTrue(has("7 Gruppe 1"))
        click("Record"); click("Platz 12, frei", 1)
        assertTrue(has("Im Programmer steht nichts für Intensität"))
        click("6 50 %"); click("Record"); click("Platz 12, frei", 1)
        assertTrue(has("12 Intensität 12"))
        click("Löschen"); click("7 Gruppe 1")
        assertTrue(has("Platz 7, frei"))
    }

    @Test fun flashAndMasterOfThePlaybackBar() = scene {
        click("1 Dimmer"); click("6 50 %")
        val p = at("Flash Dimmer")
        sendPointerEvent(PointerEventType.Move, p); frame()
        sendPointerEvent(PointerEventType.Press, p, buttons = PointerButtons(isPrimaryPressed = true), button = PointerButton.Primary); frame()
        assertEquals(100, dimmers(1)[0])
        sendPointerEvent(PointerEventType.Release, p, buttons = PointerButtons(), button = PointerButton.Primary); frame()
        assertEquals(50, dimmers(1)[0])
        val m = nodes().first { label(it) == "Master Dimmer" }.boundsInRoot
        click(Offset(m.center.x, m.bottom - 3))
        assertEquals(0, dimmers(1)[0])
    }

    // Befehle

    @Test fun digitsGoStraightToTheCommandLine() = scene {
        type("1 thru 4 @ 0 thru 90"); key(Key.Enter)
        assertEquals(listOf(0, 30, 60, 90), dimmers(1, 2, 3, 4))
        type("@ + 5"); key(Key.Enter)
        assertEquals(listOf(5, 35, 65, 95), dimmers(1, 2, 3, 4))
    }

    @Test fun keypadWritesCommands() = scene {
        click("Tasten ein- und ausblenden")
        for (k in listOf("Gruppe", "1", "@")) click(nodes().last { label(it) == k }.boundsInRoot.center)
        click(nodes().last { label(it) == "Full" }.boundsInRoot.center)
        shot("state-keypad")
        click("Enter")
        assertEquals(listOf(100, 100), dimmers(1, 4))
    }

    @Test fun arrowsStepThroughTheSelection() = scene {
        click("2 LED Par")
        key(Key.DirectionRight, alt = true)
        click("11 100 %")
        assertEquals(listOf(100, 0), dimmers(5, 6))
    }

    // Tabellen

    @Test fun draggedCellsTakeTheTypedValue() = scene(2) {
        val col = nodes().filter { label(it) == "Dimmer" && it.boundsInRoot.center.y < at("Dimmer 1").y && it.boundsInRoot.center.x > at("Dimmer 1").x + 100 }.minBy { it.boundsInRoot.top }.boundsInRoot.center.x
        drag(Offset(col, at("Dimmer 2").y), Offset(col, at("Dimmer 4").y))
        shot("state-sheet")
        type("60"); key(Key.Enter)
        assertEquals(listOf(0, 60, 60, 60, 0), dimmers(1, 2, 3, 4, 5))
        type("0 thru 100"); key(Key.Enter)
        assertEquals(listOf(0, 50, 100), dimmers(2, 3, 4))
        key(Key.Delete)
        assertEquals(listOf(0, 0, 0), dimmers(2, 3, 4))
        key(Key.DirectionDown); type("25"); key(Key.Enter)
        assertEquals(listOf(0, 25), dimmers(4, 5))
    }

    @Test fun patchTableEditsAddsAndUndoes() = scene(4) {
        val name = at("LED Par 1")
        click(name); type("Front"); key(Key.Enter)
        assertEquals("Front", demo.model.fixtures.first { it.patchId == 5 }.name)
        shot("state-patch")
        key(Key.Z, ctrl = true)
        assertEquals("LED Par 1", demo.model.fixtures.first { it.patchId == 5 }.name)
        click("Neue Fixtures"); frame(10)
        click("Anzahl erhöhen"); click("Wash RGBW", nodes().count { label(it) == "Wash RGBW" } - 1)
        shot("state-add")
        click("2 Fixtures anlegen")
        assertEquals(listOf(43, 48), demo.model.fixtures.takeLast(2).map { it.address })
    }
}
