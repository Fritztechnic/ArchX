@file:OptIn(androidx.compose.ui.InternalComposeUiApi::class)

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
import org.jetbrains.skia.Bitmap
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Bedienung der Fader mit simulierter Maus und Tastatur. */
class ValueEntryTest {
    private lateinit var demo: DemoShow.Demo
    private var time = 0L

    private fun ImageComposeScene.frame(n: Int = 3) { repeat(n) { time += 16_000_000; render(time) } }
    private fun ImageComposeScene.key(k: Key) { for (t in listOf(KeyEventType.KeyDown, KeyEventType.KeyUp)) { sendKeyEvent(KeyEvent(k, t)); frame() } }
    private fun ImageComposeScene.type(text: String) {
        for (c in text) {
            val native = java.awt.event.KeyEvent(java.awt.Label(), java.awt.event.KeyEvent.KEY_TYPED, 0L, 0, java.awt.event.KeyEvent.VK_UNDEFINED, c)
            sendKeyEvent(KeyEvent(Key.Unknown, KeyEventType.Unknown, codePoint = c.code, nativeEvent = native)); frame()
        }
    }
    private fun ImageComposeScene.click(x: Float, y: Float) {
        sendPointerEvent(PointerEventType.Move, Offset(x, y)); frame()
        sendPointerEvent(PointerEventType.Press, Offset(x, y), buttons = PointerButtons(isPrimaryPressed = true), button = PointerButton.Primary); frame()
        sendPointerEvent(PointerEventType.Release, Offset(x, y), buttons = PointerButtons(), button = PointerButton.Primary); frame()
    }
    private fun ImageComposeScene.navBrightness(): Int {
        time += 16_000_000
        return Bitmap.makeFromImage(render(time)).getColor(140, 262) and 0xFF
    }

    private fun ImageComposeScene.drag(x: Float, from: Float, to: Float, shift: Boolean = false) {
        val mods = PointerKeyboardModifiers(isShiftPressed = shift)
        val held = PointerButtons(isPrimaryPressed = true)
        sendPointerEvent(PointerEventType.Move, Offset(x, from), keyboardModifiers = mods); frame()
        sendPointerEvent(PointerEventType.Press, Offset(x, from), buttons = held, keyboardModifiers = mods, button = PointerButton.Primary); frame()
        for (i in 1..10) { sendPointerEvent(PointerEventType.Move, Offset(x, from + (to - from) * i / 10), buttons = held, keyboardModifiers = mods); frame() }
        sendPointerEvent(PointerEventType.Release, Offset(x, to), buttons = PointerButtons(), keyboardModifiers = mods, button = PointerButton.Primary); frame()
    }

    private val first get() = demo.model.fixtures.first().patchId
    private val level get() = demo.model.valueOf(first, "Dimmer") ?: error("kein Dimmer")

    /** Live-Ansicht, der erste Dimmer steht auf 50 %. Seine Bahn reicht von y 64 bis 716, der Griff ist 44 hoch. */
    private fun scene(test: ImageComposeScene.() -> Unit) {
        val store = WorkspaceStore(null, Modules.all.map { it.id }.toSet(), "fixtures")
        val scene = ImageComposeScene(1440, 900, Density(1f)) {
            var version by remember { mutableIntStateOf(0) }
            val d = remember { DemoShow.create { version++ }.also { demo = it } }
            Workspace(d.model, version, store, d.patch, masterFile = null)
        }
        try {
            scene.frame(35)
            demo.model.setValueFromUser(first, "Dimmer", 0.5f)
            scene.frame()
            scene.test()
        } finally { scene.close() }
    }

    @Test
    fun typedValueIsAppliedAndShortcutsStillWork() = scene {
        click(X, MIDDLE)
        assertEquals(0.5f, level, "Klick auf den Griff darf den Wert nicht ändern")
        type("37")
        key(Key.Enter)
        assertEquals(0.37f, level)

        // der aktive Eintrag der Seitenleiste ist heller hinterlegt, F4 ist "Patch"
        val before = navBrightness()
        key(Key.F4)
        frame(20)
        assertTrue(navBrightness() > before, "F4 hat nichts bewirkt")
    }

    @Test
    fun grabbedCapMovesWithoutJump() = scene {
        // 15 px unter der Mitte gegriffen, um ein Zehntel des Wegs nach oben
        drag(X, MIDDLE + 15, MIDDLE + 15 - TRAVEL / 10)
        assertEquals(0.6f, level, 0.005f)
    }

    @Test
    fun shiftDragIsFine() = scene {
        drag(X, MIDDLE, MIDDLE - TRAVEL / 10, shift = true)
        assertEquals(0.515f, level, 0.003f)
    }

    @Test
    fun clickOnLaneSetsValue() = scene {
        click(X, MIDDLE - TRAVEL / 4)
        assertEquals(0.75f, level, 0.005f)
    }

    private companion object {
        const val X = 292f
        const val MIDDLE = 390f
        const val TRAVEL = 608f
    }
}
