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
import androidx.compose.ui.unit.Density
import archx.gui.ui.DemoShow
import archx.gui.ui.Workspace
import archx.gui.ui.WorkspaceStore
import archx.gui.ui.modules.Modules
import org.jetbrains.skia.Bitmap
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Zahl am Fader anklicken, tippen, Enter. Danach müssen die Tastenkürzel des Fensters weiter gehen. */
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

    @Test
    fun typedValueIsAppliedAndShortcutsStillWork() {
        val store = WorkspaceStore(null, Modules.all.map { it.id }.toSet(), "fixtures")
        val scene = ImageComposeScene(1440, 900, Density(1f)) {
            var version by remember { mutableIntStateOf(0) }
            val d = remember { DemoShow.create { version++ }.also { demo = it } }
            Workspace(d.model, version, store, d.patch, masterFile = null)
        }
        try {
            scene.frame(35)
            val first = demo.model.fixtures.first().patchId
            scene.click(290f, 83f) // Zahl über dem ersten Fader
            scene.type("37")
            scene.key(Key.Enter)
            assertEquals(0.37f, demo.model.valueOf(first, "Dimmer"))

            // der aktive Eintrag der Seitenleiste ist heller hinterlegt, F4 ist "Patch"
            val before = scene.navBrightness()
            scene.key(Key.F4)
            scene.frame(20)
            assertTrue(scene.navBrightness() > before, "F4 hat nichts bewirkt")
        } finally { scene.close() }
    }
}
