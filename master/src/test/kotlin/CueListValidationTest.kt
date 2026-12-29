// Tests which cue lists a show may contain.
import dev.archx.schema.Cue
import dev.archx.schema.Showfile
import dev.archx.schema.copy
import dev.archx.schema.cue
import dev.archx.schema.cueList
import dev.archx.schema.cueValue
import patchbuilding.ExampleShow
import patchbuilding.ShowBuilder
import patchbuilding.validateShow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class CueListValidationTest {
    private fun showWith(vararg given: Cue, listId: Int = 1): Showfile = ExampleShow().exampleShow().copy {
        cueLists += cueList { id = listId; cues += given.toList() }
    }

    private fun numbered(value: Int) = cue { number = value }

    private fun assertInvalid(show: Showfile) {
        assertFailsWith<IllegalArgumentException> { validateShow(show) }
    }

    @Test
    fun ascendingCuesAreValid() = validateShow(showWith(numbered(1000), numbered(1500), numbered(2000)))

    @Test
    fun cuesOutOfOrderOrTwiceAreRejected() {
        assertInvalid(showWith(numbered(2000), numbered(1000)))
        assertInvalid(showWith(numbered(1000), numbered(1000)))
        assertInvalid(showWith(numbered(0)))
    }

    @Test
    fun listIdsMustBeUniqueAndPositive() {
        assertInvalid(showWith(numbered(1), listId = 0))
        assertInvalid(showWith(numbered(1)).copy { cueLists += cueList { id = 1 } })
    }

    @Test
    fun valuesMustBeNormalized() {
        for (bad in listOf(-0.1f, 1.1f, Float.NaN)) {
            assertInvalid(showWith(cue { number = 1; values += cueValue { patchId = 1; value = bad } }))
        }
    }

    // Deleting a fixture must not make the show unloadable.
    @Test
    fun valuesOfRemovedFixturesAreAllowed() =
        validateShow(showWith(cue { number = 1; values += cueValue { patchId = 99; value = 1f } }))

    @Test
    fun theBuilderKeepsCueLists() {
        val show = showWith(numbered(1000))
        assertEquals(show, ShowBuilder().apply { load(show) }.getShow())
    }
}
