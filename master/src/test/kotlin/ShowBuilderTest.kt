// Tests adding fixture types and patches to an editable show.
import archx.master.guilink.GuiTestShows
import patchbuilding.ShowBuilder
import patchbuilding.validateShow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ShowBuilderTest {
    private val rgb = GuiTestShows.rgb

    @Test
    fun theSameTypeIsStoredOnlyOnce() {
        val builder = ShowBuilder()
        builder.patchFixture("A", 1, rgb, 1, 1)
        builder.patchFixture("B", 2, rgb, 1, 4)
        builder.patchFixture("C", 3, GuiTestShows.panTilt, 1, 7)
        assertEquals(2, builder.getfixtureTypes().size)
        validateShow(builder.getShow())
    }

    // Used to be accepted here and only failed later, when the whole show was loaded.
    @Test
    fun patchingOverAnotherFixtureIsRejectedAndChangesNothing() {
        val builder = ShowBuilder()
        builder.patchFixture("A", 1, rgb, 1, 10)
        for (address in listOf(8, 10, 12)) {
            assertFailsWith<IllegalArgumentException> { builder.patchFixture("B", 2, GuiTestShows.panTilt, 1, address) }
        }
        assertEquals(1, builder.getfixtureTypes().size)
        builder.patchFixture("B", 2, rgb, 1, 13)
        builder.patchFixture("C", 3, rgb, 2, 10)
        assertEquals(listOf(1, 2, 3), builder.getPatch().map { it.id })
    }
}
