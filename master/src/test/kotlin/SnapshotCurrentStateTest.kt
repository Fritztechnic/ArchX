// Tests exporting a show to a raw Protobuf file.
import dev.archx.schema.Showfile
import patchbuilding.ExampleShow
import patchbuilding.SnapshotCurrentState
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

class SnapshotCurrentStateTest {
    // A path without a directory used to end in a NullPointerException.
    @Test
    fun exportsToABareFileName() {
        val target = File("snapshot-${System.nanoTime()}.bin")
        try {
            val show = ExampleShow().exampleShow()
            SnapshotCurrentState { show }.exportToBinary(target)
            assertEquals(show, Showfile.parseFrom(target.readBytes()))
        } finally {
            target.delete()
        }
    }
}
