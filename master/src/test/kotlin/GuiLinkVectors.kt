package archx.master.guilink

import archx.guilink.proto.AttributeView
import archx.guilink.proto.FixtureView
import archx.guilink.proto.MasterToGui
import archx.guilink.proto.ShowView
import archx.guilink.proto.ValueChanged
import java.io.File

/** Hilfe: liest schema/testdata/gui_link_vectors.txt (gleiche Datei wie die GUI-Tests). */
internal object GuiLinkVectors {
    class CmdVector(val name: String, val patch: Int, val attr: String, val value: Float, val wire: ByteArray)
    class ViewVector(val name: String, val message: MasterToGui, val wire: ByteArray)

    fun hex(s: String): ByteArray =
        ByteArray(s.length / 2) { i -> s.substring(2 * i, 2 * i + 2).toInt(16).toByte() }

    private fun locate(): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            val f = File(dir, "schema/testdata/gui_link_vectors.txt")
            if (f.exists()) return f
            dir = dir.parentFile
        }
        error("schema/testdata/gui_link_vectors.txt nicht gefunden (vom Arbeitsverzeichnis aus nach oben gesucht)")
    }

    private val lines: List<List<String>> by lazy {
        locate().readLines().filter { it.isNotBlank() && !it.startsWith("#") }.map { it.split("|") }
    }

    val commands: List<CmdVector> by lazy {
        lines.filter { it[0] == "cmd" }.map { CmdVector(it[1], it[2].toInt(), it[3], it[4].toFloat(), hex(it[5])) }
    }

    /** `changed` (ValueChanged) und `view` (ShowView) als fertige MasterToGui-Nachrichten. */
    val events: List<ViewVector> by lazy {
        val changed = lines.filter { it[0] == "changed" }.map {
            ViewVector(
                it[1],
                MasterToGui.newBuilder().setValueChanged(
                    ValueChanged.newBuilder().setPatchId(it[2].toInt()).setAttribute(it[3]).setValue(it[4].toFloat()),
                ).build(),
                hex(it[5]),
            )
        }
        val views = lines.filter { it[0] == "view" }.map { ViewVector(it[1], viewOf(it[2]), hex(it[3])) }
        changed + views
    }

    /** Fixtures getrennt durch ';', Fixture = patch:name:universe:address:attr=wert,attr=wert ('-' = keine). */
    private fun viewOf(spec: String): MasterToGui {
        val view = ShowView.newBuilder()
        if (spec != "-") {
            for (f in spec.split(";")) {
                val p = f.split(":")
                val fx = FixtureView.newBuilder()
                    .setPatchId(p[0].toInt()).setName(p[1]).setUniverse(p[2].toInt()).setAddress(p[3].toInt())
                for (a in p[4].split(",").filter { it.isNotEmpty() }) {
                    val kv = a.split("=")
                    fx.addAttributes(AttributeView.newBuilder().setName(kv[0]).setValue(kv[1].toFloat()))
                }
                view.addFixtures(fx)
            }
        }
        return MasterToGui.newBuilder().setShowView(view).build()
    }
}
