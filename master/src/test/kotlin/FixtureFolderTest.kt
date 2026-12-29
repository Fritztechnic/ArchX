package archx.master.app

import archx.guilink.proto.PatchData
import archx.master.guilink.withPatch
import dev.archx.schema.Showfile
import dev.archx.schema.copy
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.DisabledOnOs
import org.junit.jupiter.api.condition.OS
import org.junit.jupiter.api.io.TempDir
import patchbuilding.ExampleShow
import java.io.IOException
import java.nio.file.Path
import kotlin.io.path.writeBytes
import kotlin.io.path.writeText
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class FixtureFolderTest {
    private val par = ExampleShow().exampleShow().getFixtureTypes(0).copy { id = 0 }
    private val spot = par.copy { name = "Spot"; libraryKey = "acme/spot/6ch" }

    @Test
    fun theNumberOfATypeDependsOnlyOnItsKey() {
        val all = usableTypes(listOf(par, spot))
        assertEquals(2, all.map { it.id }.toSet().size)
        assertTrue(all.all { it.id >= 2_000_000 })
        assertEquals(all[1], usableTypes(listOf(spot)).single())
        assertEquals(1, usableTypes(listOf(spot, spot)).size)
    }

    @Test
    fun typesNoShowCouldUseAreLeftOut() {
        val broken = spot.copy { channels[0] = channels[0].copy { offset = 99 } }
        val empty = spot.copy { libraryKey = "x"; channels.clear() }
        assertEquals(listOf(par.name), usableTypes(listOf(broken, empty, par)).map { it.name })
    }

    @Test
    fun aTypeMovesIntoTheShowWithTheFirstFixture() {
        val library = usableTypes(listOf(spot))
        val show = Showfile.newBuilder().setName("Neu").build()
        val entry = PatchData.newBuilder().setId(1).setNumber(1).setName("Spot 1").setTypeId(library[0].id).setUniverse(1).setAddress(1).build()
        val changed = withPatch(show, listOf(entry), library)
        assertEquals(library, changed.fixtureTypesList)
        // danach braucht die Show die Bibliothek nicht mehr
        assertEquals(1, withPatch(changed, listOf(entry)).fixtureTypesCount)
        assertFailsWith<IllegalArgumentException> { withPatch(show, listOf(entry)) }
    }

    @Test
    @DisabledOnOs(OS.WINDOWS)
    fun theReaderDeliversTheTypes(@TempDir dir: Path) {
        dir.resolve("raw").writeBytes(Showfile.newBuilder().addFixtureTypes(spot).build().toByteArray())
        val reader = dir.resolve("reader").apply { writeText("#!/bin/sh\necho 'x.json: kaputt' >&2\ncat \"\$1/raw\"\n"); toFile().setExecutable(true) }
        assertEquals(listOf("Spot"), readFixtures(reader.toString(), dir.toString()).map { it.name })
        assertFailsWith<IOException> { readFixtures(reader.toString(), "$dir/missing") }
    }
}
