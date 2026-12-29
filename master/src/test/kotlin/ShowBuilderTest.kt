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
}
