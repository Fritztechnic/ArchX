package archx.master.app

import archx.master.guilink.GuiLinkServer
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class MasterConfigTest {
    private fun parse(vararg args: String) = MasterConfig.parse(arrayOf(*args))

    private fun config(vararg args: String): MasterConfig {
        val r = parse(*args)
        assertIs<MasterConfig.Args.Run>(r, "erwartet Run, war $r")
        return r.config
    }

    /** Erwartet eine Ablehnung, deren Meldung [needle] enthält (die Option muss benannt sein). */
    private fun assertInvalid(needle: String, vararg args: String) {
        val r = parse(*args)
        assertIs<MasterConfig.Args.Invalid>(r, "sollte abgelehnt werden: ${args.toList()} -> $r")
        assertTrue(r.message.contains(needle), "Meldung nennt '$needle' nicht: ${r.message}")
    }

    @Test
    fun noArgumentsGiveTheDefaults() {
        val c = config()
        assertEquals(GuiLinkServer.DEFAULT_GUI_PORT, c.guiPort)
        assertEquals("127.0.0.1", c.dmxHost)
        assertEquals(MasterConfig.DEFAULT_DMX_PORT, c.dmxPort)
        assertEquals(MasterConfig(), c)
    }

    @Test
    fun allOptionsAreApplied() {
        val c = config("--gui-port", "5000", "--dmx-host", "localhost", "--dmx-port", "6000")
        assertEquals(MasterConfig(guiPort = 5000, dmxHost = "localhost", dmxPort = 6000), c)
    }

    @Test
    fun helpIsRecognizedInBothSpellings() {
        assertEquals(MasterConfig.Args.Help, parse("--help"))
        assertEquals(MasterConfig.Args.Help, parse("-h"))
        assertEquals(MasterConfig.Args.Help, parse("--gui-port", "5000", "--help"))
    }

    @Test
    fun theLastOccurrenceOfAnOptionWins() {
        assertEquals(2000, config("--gui-port", "1000", "--gui-port", "2000").guiPort)
    }

    @Test
    fun guiPortAcceptsZeroAndTheMaximum() {
        assertEquals(0, config("--gui-port", "0").guiPort)
        assertEquals(65535, config("--gui-port", "65535").guiPort)
    }

    @Test
    fun invalidPortValuesAreRejectedNotTruncated() {
        for (bad in listOf("65536", "70000", "-1", "abc", "12abc", "", "1.5", " 5")) {
            assertInvalid("--gui-port", "--gui-port", bad)
            assertInvalid("--dmx-port", "--dmx-port", bad)
        }
    }

    @Test
    fun dmxPortZeroIsRejectedButOneIsFine() {
        assertInvalid("--dmx-port", "--dmx-port", "0")
        assertEquals(1, config("--dmx-port", "1").dmxPort)
    }

    @Test
    fun dmxHostMustNotBeBlank() {
        assertInvalid("--dmx-host", "--dmx-host", "")
        assertInvalid("--dmx-host", "--dmx-host", "   ")
        assertEquals("192.168.1.20", config("--dmx-host", "192.168.1.20").dmxHost)
        assertEquals("my-host.local", config("--dmx-host", "my-host.local").dmxHost)
    }

    @Test
    fun aMissingValueIsAnErrorNamingTheOption() {
        for (opt in listOf("--gui-port", "--dmx-host", "--dmx-port")) assertInvalid(opt, opt)
    }

    @Test
    fun anOptionIsNotAcceptedAsAValue() {
        assertInvalid("--gui-port", "--gui-port", "--dmx-port", "5")
    }

    @Test
    fun unknownOptionsAndLooseWordsAreInvalid() {
        assertInvalid("--bogus", "--bogus")
        assertInvalid("stray", "stray")
        assertInvalid("extra", "--gui-port", "5000", "extra")
    }

    @Test
    fun aFailedParseNeverThrows() {
        // Kein NumberFormatException o. Ä.: ungültige Zahlen liefern Invalid.
        assertIs<MasterConfig.Args.Invalid>(parse("--gui-port", "99999999999999999999"))
    }

    @Test
    fun theMessageQuotesTheRejectedValue() {
        assertInvalid("'70000'", "--gui-port", "70000")
        assertInvalid("'0'", "--dmx-port", "0")
    }

    @Test
    fun showOptionsAreApplied() {
        val c = config("--show", "tour.archx", "--show-dir", "shows", "--autosave-dir", "backups", "--interpreter", "/opt/archx/interpreter")
        assertEquals(listOf("tour.archx", "shows", "backups", "/opt/archx/interpreter"), listOf(c.showFile, c.showDir, c.autosaveDir, c.interpreter))
        assertEquals("ofl" to "/opt/reader", config("--fixture-dir", "ofl", "--fixture-reader", "/opt/reader").let { it.fixtureDir to it.fixtureReader })
        for (opt in listOf("--show", "--show-dir", "--autosave-dir", "--interpreter", "--fixture-dir", "--fixture-reader")) {
            assertInvalid(opt, opt)
            assertInvalid(opt, opt, " ")
        }
        assertInvalid("--autosave-dir", "--autosave-dir", "backups")
        assertEquals("backups", config("--show-dir", "shows", "--autosave-dir", "backups").autosaveDir)
    }
}
