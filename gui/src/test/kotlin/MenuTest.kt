@file:OptIn(androidx.compose.ui.InternalComposeUiApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)

package archx.gui

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import archx.gui.panel.ShowStore
import archx.gui.ui.MenuPage
import archx.gui.ui.Settings
import archx.gui.ui.Showing
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Das Menü hinter dem Logo. */
class MenuTest : UiTest() {
    private fun ImageComposeScene.open(page: MenuPage) { click("Menü"); click(page.label); frame(10) }
    private fun ImageComposeScene.onDesk() = has("Befehlszeile") && !has("Menü schließen")

    @Test fun theLogoOpensAndClosesTheMenu() = scene {
        assertTrue(onDesk())
        click("Menü"); frame(10)
        for (p in MenuPage.entries) assertTrue(has(p.label), "${p.label} fehlt")
        assertTrue(!onDesk() && has("Blackout"), "Blackout muss im Menü erreichbar bleiben")
        click("Menü"); frame(10); assertTrue(onDesk())
        key(Key.M, ctrl = true); frame(10); assertFalse(onDesk())
        key(Key.Escape); frame(10); assertTrue(onDesk())
        click("Menü"); click("Menü schließen"); frame(10); assertTrue(onDesk())
    }

    @Test fun everyPageOpensAndIsRemembered() = scene {
        for (p in MenuPage.entries) {
            open(p); shot("menu-${p.name.lowercase()}")
            click("Menü"); click("Menü"); frame(10)
            assertTrue(nodes().any { label(it) == p.label && it.config.getOrNull(SemanticsProperties.Selected) == true }, "${p.label} ist nicht mehr offen")
            click("Menü"); frame(10)
        }
    }

    @Test fun theMenuFitsASmallWindow() = scene(width = 700, height = 520) {
        for (p in listOf(MenuPage.PATCH, MenuPage.SETTINGS, MenuPage.KEYS)) { open(p); shot("menu-small-${p.name.lowercase()}"); click("Menü"); frame(10) }
        assertTrue(onDesk())
    }

    @Test fun escapeFirstDropsThePatchSelection() = scene {
        open(MenuPage.PATCH)
        click("LED Par 1"); key(Key.Escape); key(Key.Escape); frame(10)
        assertTrue(onDesk())
    }

    @Test fun deskKeysDoNothingBehindTheMenu() {
        val d = archx.gui.ui.DemoShow.create {}
        cues = archx.gui.ui.DemoShow.cues(d.model)
        scene(5) {
            open(MenuPage.STATUS)
            key(Key.Spacebar); type("1"); key(Key.K, ctrl = true); wait(2500)
            assertEquals(0f, value(5, "Blue"), "Leertaste hat hinter dem Menü einen Cue gestartet")
            key(Key.F1); frame(10); assertTrue(onDesk(), "F-Tasten führen zurück zur Ansicht")
        }
    }

    @Test fun settingsTakeEffectAtOnce() {
        settings = Settings()
        scene(5) {
            assertTrue(has("Regler ein- und ausblenden"))
            open(MenuPage.SETTINGS)
            click("5 s"); click("130 %"); frame(10); shot("menu-settings-large"); click("Menü"); shot("desk-large"); click("Menü"); frame(10)
            assertEquals(1.3f, settings.scale)
            click("Nie"); assertEquals(Showing.OFF, settings.belts)
            click("100 %"); frame(10)
            click("Menü"); frame(10)
            assertTrue(nodes().any { label(it) == "Regler ein- und ausblenden" && it.config.getOrNull(SemanticsProperties.Selected) == false })
            click("Befehlszeile"); type("1 full"); key(Key.Enter); click("Record"); click("Platz 3, frei"); frame(5)
            assertEquals(5f, cues.at(3)!!.cues.single().fade)
        }
    }

    @Test fun savingUnderANewNameStaysOnThePage() {
        val dir = java.nio.file.Files.createTempDirectory("archx-menu").toFile()
        scene(0, dir) {
            open(MenuPage.SHOW)
            click("Speichern unter …"); key(Key.Enter); frame(10)
            assertTrue(has("geöffnet") && has("Menü schließen"))
            click(ShowStore.DEFAULT); frame(10)
            assertTrue(onDesk(), "nach dem Öffnen geht es zurück ans Pult")
        }
        dir.deleteRecursively()
    }
}
