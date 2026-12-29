package archx.gui

import archx.gui.ui.Settings
import archx.gui.ui.Showing
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class SettingsTest {
    private val dir = Files.createTempDirectory("archx-settings").toFile().apply { deleteOnExit() }

    @Test fun settingsSurviveARestart() {
        val file = java.io.File(dir, "neu/gui-settings.txt")
        val s = Settings(file).apply { scale = 1.15f; belts = Showing.OFF; faders = Showing.ON; glow = false; spaceGo = false; fade = 0f }
        assertNull(s.save())
        assertEquals(s.encoded(), Settings(file).encoded())
    }

    @Test fun nonsenseInTheFileKeepsTheDefaults() {
        val file = java.io.File(dir, "kaputt.txt").apply { writeText("scale=99\nbelts=VIELLEICHT\nfade=NaN\nglow\n\nneu=1\nspaceGo=false\n") }
        val s = Settings(file)
        assertEquals(Settings().apply { spaceGo = false }.encoded(), s.encoded())
    }

    @Test fun aFailedSaveSaysSo() {
        val blocked = java.io.File(dir, "datei").apply { writeText("x") }
        assertNotNull(Settings(java.io.File(blocked, "gui-settings.txt")).save())
    }
}
