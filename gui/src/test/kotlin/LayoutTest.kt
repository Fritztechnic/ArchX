package archx.gui

import archx.gui.ui.*
import org.junit.jupiter.api.Test
import java.nio.file.Files
import kotlin.test.assertEquals
import kotlin.test.assertNull

class LayoutTest {
    private val known = setOf("a", "b", "c")
    private val l = Layout.Split(true, Layout.Leaf("a"), Layout.Leaf("b"), 0.3f)

    @Test fun roundTrip() {
        val all = listOf(WorkspaceDef("Eins", l), WorkspaceDef("Zwei", Layout.Leaf("c")))
        assertEquals(all, LayoutCodec.decodeAll(LayoutCodec.encode(all), known, "a"))
    }

    @Test fun badInputIsSanitised() {
        val t = "Ok\th(0.5,a,zzz)\nkaputt\th(\nFlach\tv(9,a,b)"
        val r = LayoutCodec.decodeAll(t, known, "a")
        assertEquals(listOf("Ok", "Flach"), r.map { it.name })
        assertEquals(listOf("a", "a"), r[0].layout.moduleIds())
        assertEquals(0.9f, (r[1].layout as Layout.Split).fraction.coerceAtMost(0.9f))
    }

    @Test fun removeLiftsSibling() {
        assertEquals(Layout.Leaf("b"), l.removeAt(listOf(0)))
        assertNull(Layout.Leaf("a").removeAt(emptyList()))
    }

    @Test fun splitAndSetModule() {
        val s = Layout.Leaf("a").splitAt(emptyList(), false, "b") as Layout.Split
        assertEquals(listOf("a", "b"), s.moduleIds())
        assertEquals(listOf("c", "b"), s.setModule(listOf(0), "c").moduleIds())
    }

    @Test fun storeSavesAndLoads() {
        val f = Files.createTempDirectory("archx").resolve("w.txt").toFile()
        val s = WorkspaceStore(f, known, "a")
        s.items.clear(); s.items.add(WorkspaceDef("X", l)); s.save()
        assertEquals(listOf(WorkspaceDef("X", l)), WorkspaceStore(f, known, "a").items.toList())
    }
}
