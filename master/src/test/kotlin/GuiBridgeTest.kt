package archx.master.guilink

import archx.guilink.proto.GuiToMaster
import archx.guilink.proto.PlaybackCommand
import archx.guilink.proto.SetValue
import archx.master.dmxlink.OutputLink
import dev.archx.master.ValueEngine
import dev.archx.schema.Attribute
import org.junit.jupiter.api.Test
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.abs
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import archx.master.guilink.GuiTestShows as S

public class RecordingOutput : OutputLink {
    val frames = CopyOnWriteArrayList<Pair<Int, ByteArray>>()
    override fun sendFrame(universe: Int, data: ByteArray) {
        frames += universe to data.copyOf()
    }
}

private fun cmd(patch: Int, attr: String, value: Float): GuiToMaster =
    GuiToMaster.newBuilder().setSetValue(SetValue.newBuilder().setPatchId(patch).setAttribute(attr).setValue(value)).build()

private fun near(expected: Float, actual: Float) = assertTrue(abs(expected - actual) < 1e-6f, "erwartet $expected, war $actual")

class GuiBridgeTest {
    private val out = RecordingOutput()

    /** Patch 1: RGBD @ Universum 1/1, Patch 2: RGB @ Universum 2/10, Patch 3: PanTilt @ Universum 2/20. */
    private fun bridge(vararg extra: S.PatchSpec): GuiBridge {
        val show = S.show(
            S.PatchSpec("A", S.rgbDimmer, 1, 1),
            S.PatchSpec("B", S.rgb, 2, 10),
            S.PatchSpec("Kopf", S.panTilt, 2, 20),
            *extra,
        )
        return GuiBridge(ValueEngine(show), out)
    }

    private fun byteAt(frame: ByteArray, index: Int) = frame[index].toInt() and 0xFF

    // ------------------------------------------------------------ Befehle -> Engine -> Ausgabe

    @Test
    fun linkUniverseIsShowUniverseMinusOne() {
        assertEquals(0, linkUniverseOf(1))
        assertEquals(1, linkUniverseOf(2))
    }

    @Test
    fun aCommandSendsExactlyOneFrameForTheUniverseOfThatPatch() {
        val b = bridge()
        b.onCommand(cmd(1, "Red", 1f))
        assertEquals(1, out.frames.size)
        assertEquals(0, out.frames[0].first)                    // Show-Universum 1 -> Leitung 0
        assertEquals(512, out.frames[0].second.size)
        assertEquals(255, byteAt(out.frames[0].second, 1))      // Rot liegt bei Adresse 1 + Offset 2
        assertEquals(0, byteAt(out.frames[0].second, 0))        // Dimmer unberührt
        assertEquals(1L, b.stats.commandsApplied)
    }

    @Test
    fun theFrameContainsTheOtherPatchesOfThatUniverseToo() {
        val b = bridge()
        b.onCommand(cmd(2, "Blue", 1f))                         // Patch 2 @ Universum 2, Adresse 10
        b.onCommand(cmd(3, "Dimmer", 1f))                       // Patch 3 @ Universum 2, Adresse 20
        val last = out.frames.last()
        assertEquals(1, last.first)
        assertEquals(255, byteAt(last.second, 9 + 2))           // Blau von Patch 2 ist noch gesetzt
        assertEquals(255, byteAt(last.second, 19 + 4))          // Dimmer von Patch 3 (Offset 5)
        assertEquals(128, byteAt(last.second, 19))              // Pan-Standard (Mitte) aus dem Fixture-Typ
    }

    @Test
    fun valuesAreClampedBeforeTheyReachTheEngine() {
        val b = bridge()
        b.onCommand(cmd(1, "Red", 1.5f))
        assertEquals(255, byteAt(out.frames.last().second, 1))
        b.onCommand(cmd(1, "Red", -3f))
        assertEquals(0, byteAt(out.frames.last().second, 1))
        near(0f, b.initialView().showView.fixturesList[0].attributesList.first { it.name == "Red" }.value)
    }

    @Test
    fun virtualDimmerScalesTheColorsOfThatPatch() {
        val show = S.show(S.PatchSpec("V", S.rgb, 1, 1, vDimmer = true))
        val b = GuiBridge(ValueEngine(show), out)
        b.onCommand(cmd(1, "Red", 1f))
        assertEquals(0, byteAt(out.frames.last().second, 0))     // Virtual Dimmer noch ohne Wert -> dunkel
        b.onCommand(cmd(1, "Dimmer", 0.5f))
        assertEquals(128, byteAt(out.frames.last().second, 0))   // 1.0 * 0.5 * 255 = 127.5 -> 128
    }

    @Test
    fun otherSourcesInTheEngineAreMergedWithHtp() {
        val engine = ValueEngine(S.show(S.PatchSpec("A", S.rgbDimmer, 1, 1)))
        val b = GuiBridge(engine, out)
        engine.setValue(99, 1, Attribute.ATTRIBUTE_INTENSITY, 0.8f)    // z. B. ein Pult
        b.onCommand(cmd(1, "Dimmer", 0.5f))
        assertEquals(204, byteAt(out.frames.last().second, 0))         // der höhere Wert gewinnt (HTP)
    }

    // ------------------------------------------------------------ ungültige Befehle

    @Test
    fun invalidCommandsAreCountedAndIgnoredWithoutOutputOrException() {
        val b = bridge()
        b.onCommand(cmd(99, "Red", 0.5f))                      // unbekannter Patch
        b.onCommand(cmd(1, "Foo", 0.5f))                       // unbekannter Attributname
        b.onCommand(cmd(1, "Pan", 0.5f))                       // Attribut ohne Kanal an diesem Patch
        b.onCommand(cmd(1, "Red", Float.NaN))
        b.onCommand(cmd(1, "Red", Float.POSITIVE_INFINITY))
        b.onCommand(cmd(1, "Red", Float.NEGATIVE_INFINITY))
        b.onCommand(GuiToMaster.getDefaultInstance())          // kein oneof gesetzt
        assertEquals(0, out.frames.size)
        assertEquals(7L, b.stats.commandsRejected)
        assertEquals(0L, b.stats.commandsApplied)
    }

    @Test
    fun patchesWithoutOutputAreRejected() {
        val show = S.withRawPatch(S.show(S.PatchSpec("A", S.rgb, 1, 1)), id = 50, typeId = 1, universe = 0, address = 0)
        val b = GuiBridge(ValueEngine(show), out)
        b.onCommand(cmd(50, "Red", 1f))                        // Universum 0 -> Leitung -1: darf nie ausgegeben werden
        assertEquals(0, out.frames.size)
        assertEquals(1L, b.stats.commandsRejected)
    }

    @Test
    fun aRejectedCommandDoesNotDisturbTheStateOfValidOnes() {
        val b = bridge()
        b.onCommand(cmd(1, "Red", 1f))
        b.onCommand(cmd(1, "Foo", 1f))
        b.onCommand(cmd(1, "Green", 1f))
        assertEquals(2, out.frames.size)
        assertEquals(255, byteAt(out.frames.last().second, 1))
        assertEquals(255, byteAt(out.frames.last().second, 2))
    }

    // ------------------------------------------------------------ Sicht und Wahrheit des Masters

    @Test
    fun theInitialViewShowsDefaultsAndLastGuiValuesAfterEveryConnect() {
        val b = bridge()
        near(32768f / 65535f, b.initialView().showView.fixturesList[2].attributesList.first { it.name == "Pan" }.value)
        b.onCommand(cmd(1, "Red", 0.25f))
        repeat(2) {   // "neu verbinden": der Stand bleibt im Master
            val a1 = b.initialView().showView.fixturesList[0].attributesList.first { it.name == "Red" }
            near(0.25f, a1.value)
        }
    }

    @Test
    fun publishAllSendsOneFramePerUniverseAscendingWithDefaults() {
        val b = bridge()
        b.publishAll()
        assertEquals(listOf(0, 1), out.frames.map { it.first })
        assertEquals(128, byteAt(out.frames[1].second, 19))     // Pan-Mitte schon vor der ersten Bedienung
        assertEquals(0L, b.stats.commandsApplied)
    }

    // ------------------------------------------------------------ Threads

    @Test
    fun concurrentCommandsLeaveAConsistentState() {
        val b = bridge()
        val errors = CopyOnWriteArrayList<Throwable>()
        val attrs = listOf(1 to "Red", 1 to "Green", 2 to "Blue", 3 to "Dimmer")
        val threads = attrs.map { (patch, name) ->
            Thread {
                try {
                    repeat(2_000) { i -> b.onCommand(cmd(patch, name, (i % 100) / 100f)) }
                    b.onCommand(cmd(patch, name, 1f))
                } catch (t: Throwable) {
                    errors += t
                }
            }
        }
        threads.forEach { it.start() }
        threads.forEach { it.join(10_000) }
        assertTrue(errors.isEmpty(), "Fehler: $errors")
        val view = b.initialView().showView.fixturesList
        near(1f, view[0].attributesList.first { it.name == "Red" }.value)
        near(1f, view[0].attributesList.first { it.name == "Green" }.value)
        near(1f, view[1].attributesList.first { it.name == "Blue" }.value)
        near(1f, view[2].attributesList.first { it.name == "Dimmer" }.value)
    }

    /** Bleibt der erste Rahmen unterwegs hängen, darf der zweite ihn nicht überholen: sonst steht am Ende der alte Stand. */
    @Test
    fun framesLeaveInTheOrderOfTheCommands() {
        val sent = CopyOnWriteArrayList<ByteArray>()
        val firstIsSending = java.util.concurrent.CountDownLatch(1)
        val slow = OutputLink { _, data ->
            if (firstIsSending.count > 0) {
                firstIsSending.countDown()
                Thread.sleep(150)
            }
            sent += data
        }
        val b = GuiBridge(ValueEngine(S.show(S.PatchSpec("A", S.rgb, 1, 1))), slow)
        val first = Thread { b.onCommand(cmd(1, "Red", 1f)) }.apply { start() }
        assertTrue(firstIsSending.await(2, java.util.concurrent.TimeUnit.SECONDS))
        val second = Thread { b.onCommand(cmd(1, "Green", 1f)) }.apply { start() }
        first.join(2000)
        second.join(2000)
        assertEquals(2, sent.size)
        assertEquals(255, byteAt(sent.last(), 1))
    }

    // ------------------------------------------------------------ Zellen

    /** Gemeinsamer Dimmer 1, Zelle 1 mit Rot 2, Zelle 2 mit Rot 3. */
    private val twoCells = S.type(
        "Bar", S.channel(1, Attribute.ATTRIBUTE_INTENSITY),
        cells = listOf(S.cell(1, S.channel(2, Attribute.ATTRIBUTE_RED)), S.cell(2, S.channel(3, Attribute.ATTRIBUTE_RED))),
    ).toBuilder().setChannelCount(3).build()

    private fun cellCmd(patch: Int, cell: Int, attr: String, value: Float): GuiToMaster =
        cmd(patch, attr, value).toBuilder().apply { setValueBuilder.cell = cell }.build()

    @Test
    fun aCellCommandMovesOnlyThatCell() {
        val b = GuiBridge(ValueEngine(S.show(S.PatchSpec("Bar", twoCells, 1, 1))), out)
        b.onCommand(cellCmd(1, 2, "Red", 1f))
        assertEquals(listOf(0, 0, 255), (0..2).map { byteAt(out.frames.last().second, it) })
    }

    @Test
    fun commandsForUnknownCellsAreRejected() {
        val b = GuiBridge(ValueEngine(S.show(S.PatchSpec("Bar", twoCells, 1, 1))), out)
        b.onCommand(cellCmd(1, 3, "Red", 1f))
        b.onCommand(cellCmd(1, 1, "Dimmer", 1f))                // den Dimmer gibt es nur für das ganze Fixture
        assertEquals(2L, b.stats.commandsRejected)
        assertEquals(0, out.frames.size)
    }

    // ------------------------------------------------------------ Grand Master und Blackout

    private fun master(change: archx.guilink.proto.SetMaster.Builder.() -> Unit): GuiToMaster =
        GuiToMaster.newBuilder().setSetMaster(archx.guilink.proto.SetMaster.newBuilder().apply(change)).build()

    @Test
    fun theGrandMasterReachesEveryUniverse() {
        val b = bridge()
        b.onCommand(cmd(1, "Dimmer", 1f))
        out.frames.clear()
        b.onCommand(master { grandMaster = 0.4f })
        assertEquals(listOf(0, 1), out.frames.map { it.first })
        assertEquals(102, byteAt(out.frames[0].second, 0))
    }

    @Test
    fun onlyTheGivenMasterFieldChangesAndANewGuiSeesBoth() {
        val b = bridge()
        b.onCommand(master { grandMaster = 0.5f })
        b.onCommand(master { blackout = true })
        val state = b.initialMessages().single { it.hasMasterState() }.masterState
        near(0.5f, state.grandMaster)
        assertTrue(state.blackout)
        b.onCommand(master { grandMaster = Float.NaN })
        assertEquals(1L, b.stats.commandsRejected)
    }

    // ------------------------------------------------------------ Cuelisten

    private var now = 0L

    private fun clockedBridge() = GuiBridge(
        ValueEngine(S.show(S.PatchSpec("A", S.rgbDimmer, 1, 1), S.PatchSpec("B", S.rgb, 2, 10))), out, clock = { now },
    )

    private fun message(change: GuiToMaster.Builder.() -> Unit): GuiToMaster = GuiToMaster.newBuilder().apply(change).build()

    private fun record(number: Int, fade: Int = 0) = message { recordCueBuilder.setCueListId(1).setNumber(number).setFadeMs(fade) }

    private fun play(action: PlaybackCommand.Action, number: Int = 0) =
        message { playbackBuilder.setCueListId(1).setAction(action).setCueNumber(number) }

    private val clear = message { clearValuesBuilder }

    private fun changes(b: GuiBridge) = b.takeUpdates().filter { it.hasValueChanged() }
        .associate { it.valueChanged.run { "$patchId $attribute" to value } }

    @Test
    fun aRecordedLookFadesInAgainAndReachesOutputAndGui() {
        val b = clockedBridge()
        b.onCommand(cmd(1, "Dimmer", 1f))
        b.onCommand(cmd(2, "Red", 1f))
        assertEquals(emptyMap(), changes(b), "eigene Werte kommen nie zurück")
        b.onCommand(record(1000, fade = 1000))
        b.onCommand(clear)
        assertEquals(0, byteAt(out.frames.last { it.first == 0 }.second, 0))
        assertEquals(mapOf("1 Dimmer" to 0f, "2 Red" to 0f), changes(b))

        b.onCommand(play(PlaybackCommand.Action.GO))
        now = 400_000_000
        out.frames.clear()
        b.tick()
        assertEquals(listOf(0, 1), out.frames.map { it.first })
        assertEquals(102, byteAt(out.frames[0].second, 0))
        assertEquals(102, byteAt(out.frames[1].second, 9))
        near(0.4f, changes(b).getValue("1 Dimmer"))
        assertEquals(0L, b.stats.commandsRejected)
    }

    @Test
    fun cuesWithoutTimeActAtOnceAndIdleTicksSendNothing() {
        val b = clockedBridge()
        b.onCommand(cmd(1, "Red", 1f))
        b.onCommand(record(1000))
        b.onCommand(clear)
        b.onCommand(play(PlaybackCommand.Action.GO))
        assertEquals(255, byteAt(out.frames.last().second, 1))
        out.frames.clear()
        repeat(3) { b.tick() }
        assertEquals(0, out.frames.size)
        b.onCommand(play(PlaybackCommand.Action.RELEASE))
        assertEquals(0, byteAt(out.frames.last().second, 1))
    }

    @Test
    fun aNewGuiSeesTheRunningCueAndItsValues() {
        val b = clockedBridge()
        b.onCommand(cmd(1, "Red", 1f))
        b.onCommand(record(0))
        b.onCommand(record(0))
        b.onCommand(clear)
        b.onCommand(play(PlaybackCommand.Action.GOTO, 1000))
        val first = b.initialMessages()
        assertEquals(1f, first[0].showView.fixturesList[0].attributesList.first { it.name == "Red" }.value)
        val state = first.single { it.hasPlaybackState() }.playbackState
        assertEquals(listOf(1000, 2000), state.cuesList.map { it.number })
        assertEquals(listOf(1000, 2000), listOf(state.current, state.next))
        assertEquals(emptyList(), b.takeUpdates(), "alles schon in der ersten Sicht")
    }

    @Test
    fun recordedCuesArePartOfTheShow() {
        val b = clockedBridge()
        assertEquals(0L, b.showRevision)
        b.onCommand(cmd(1, "Red", 0.5f))
        assertEquals(0L, b.showRevision, "Regler ändern die Show nicht")
        b.onCommand(record(1000))
        val list = b.currentShow().cueListsList.single()
        near(0.5f, list.cuesList.single().valuesList.single().value)
        patchbuilding.validateShow(b.currentShow())
        b.onCommand(message { deleteCueBuilder.setCueListId(1).setNumber(1000) })
        assertEquals(0, b.currentShow().cueListsList.single().cuesCount)
        assertEquals(2L, b.showRevision)
    }

    @Test
    fun impossibleCueCommandsAreRejected() {
        val b = clockedBridge()
        b.onCommand(record(1000))                                       // es gibt nichts aufzunehmen
        b.onCommand(play(PlaybackCommand.Action.GO))                    // keine Liste
        b.onCommand(cmd(1, "Red", 1f))
        b.onCommand(record(1000, fade = -1))                            // uint32 über 2^31
        b.onCommand(message { recordCueBuilder.setNumber(1000) })       // Liste 0
        b.onCommand(record(1000))
        b.onCommand(play(PlaybackCommand.Action.BACK))                  // läuft noch nicht
        b.onCommand(play(PlaybackCommand.Action.GOTO, 7))
        b.onCommand(message { playbackBuilder.setCueListId(1).setActionValue(99) })
        assertEquals(7L, b.stats.commandsRejected)
    }
}
