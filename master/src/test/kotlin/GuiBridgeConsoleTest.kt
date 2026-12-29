package archx.master.guilink

import archx.guilink.proto.CueListData
import archx.guilink.proto.GuiToMaster
import archx.guilink.proto.MasterToGui
import archx.guilink.proto.PatchData
import archx.guilink.proto.PlaybackCommand
import archx.guilink.proto.SetValue
import com.google.protobuf.ByteString
import dev.archx.master.ValueEngine
import dev.archx.schema.Attribute
import patchbuilding.GenericFixtures
import patchbuilding.ShowBuilder
import patchbuilding.validateShow
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import archx.master.guilink.GuiTestShows as S

/** Alles, was das Pult über einzelne Werte hinaus schickt. */
class GuiBridgeConsoleTest {
    private var now = 0L
    private val out = RecordingOutput()
    private val b = GuiBridge(
        ValueEngine(S.show(S.PatchSpec("A", S.rgbDimmer, 1, 1), S.PatchSpec("B", S.rgb, 2, 10))), out, clock = { now },
    )

    private fun send(change: GuiToMaster.Builder.() -> Unit) = b.onCommand(GuiToMaster.newBuilder().apply(change).build())
    private fun value(patch: Int, name: String, level: Float, change: SetValue.Builder.() -> Unit = {}): SetValue =
        SetValue.newBuilder().setPatchId(patch).setAttribute(name).setValue(level).apply(change).build()
    private fun hold(patch: Int, name: String, level: Float, change: SetValue.Builder.() -> Unit = {}) =
        send { setValue = value(patch, name, level) { override = true; change() } }

    private fun play(action: PlaybackCommand.Action, list: Int = 1, fade: Int = 0) =
        send { playbackBuilder.setCueListId(list).setAction(action).setFadeMs(fade) }

    private fun list(vararg values: SetValue, id: Int = 1, name: String = "Akt", fade: Int = 0): CueListData = CueListData.newBuilder()
        .setId(id).setName(name).setSlot(4).setColor(2).setLoop(true)
        .also { it.addCuesBuilder().setId(9).setNumber(1500).setName("Auf").setFadeMs(fade).addAllValues(values.toList()) }
        .build()

    /** Kanal ab 1 im letzten Rahmen des Universums [link]. */
    private fun dmx(link: Int, channel: Int) = out.frames.last { it.first == link }.second[channel - 1].toInt() and 0xFF
    private fun news(): Map<String, Float> = b.takeUpdates().filter { it.hasValueChanged() }
        .associate { it.valueChanged.run { "$patchId $attribute" to value } }
    private fun session() = b.initialMessages().single { it.hasSession() }.session

    @Test
    fun theProgrammerWinsOverARunningListAndReleasesToIt() {
        send { putCueList = list(value(1, "Dimmer", 1f)) }
        play(PlaybackCommand.Action.GO)
        assertEquals(mapOf("1 Dimmer" to 1f), news())
        hold(1, "Dimmer", 0.2f)
        assertEquals(51, dmx(0, 1))
        assertEquals(emptyMap(), news())
        send { releaseValueBuilder.setPatchId(1).setAttribute("Dimmer") }
        assertEquals(255, dmx(0, 1))
        assertEquals(mapOf("1 Dimmer" to 1f), news())
    }

    @Test
    fun aFadeUnderTheProgrammerStaysHiddenFromTheGui() {
        send { putCueList = list(value(1, "Dimmer", 1f), fade = 1000) }
        hold(1, "Dimmer", 0.5f)
        play(PlaybackCommand.Action.GO)
        now = 500_000_000
        b.tick()
        assertEquals(emptyMap(), news())
    }

    @Test
    fun anEffectInTheProgrammerMovesOutputAndGui() {
        send { setTempoBuilder.bpm = 60 }
        hold(1, "Red", 0.5f) { effectBuilder.setWave(4).setSize(1f).setBeats(2f) }
        b.tick()
        assertEquals(255, dmx(0, 2))
        now = 1_100_000_000
        b.tick()
        assertEquals(0, dmx(0, 2))
        assertEquals(mapOf("1 Red" to 0f), news())
        hold(1, "Red", 0.4f)
        now = 1_500_000_000
        b.tick()
        assertEquals(102, dmx(0, 2))
    }

    @Test
    fun aBrokenEffectIsRejected() {
        hold(1, "Red", 0.5f) { effectBuilder.setSize(1f) }                       // Dauer 0
        hold(1, "Red", 0.5f) { effectBuilder.setSize(1f).setBeats(1f).setWave(99) }
        hold(1, "Red", 0.5f) { effectBuilder.setSize(Float.NaN).setBeats(1f) }
        assertEquals(3, b.stats.commandsRejected)
        assertEquals(0, session().programmerCount)
    }

    @Test
    fun groupMastersMultiplyAndAFlashEndsWithTheConnection() {
        hold(1, "Dimmer", 1f)
        fun groups(flash: Boolean) = send {
            setGroupMastersBuilder.apply {
                addGroupsBuilder().setName("Vorn").setLevel(0.5f).addTargetsBuilder().patchId = 1
                addGroupsBuilder().setName("Alle").setLevel(0.4f).setFlash(flash).addTargetsBuilder().patchId = 1
            }
        }
        groups(flash = false)
        assertEquals(51, dmx(0, 1))
        groups(flash = true)
        assertEquals(255, dmx(0, 1))
        b.onDisconnected()
        assertEquals(51, dmx(0, 1))
        val state = b.initialMessages().single { it.hasMasterState() }.masterState
        assertEquals(listOf("Vorn" to 0.5f, "Alle" to 0.4f), state.groupsList.map { it.name to it.level })
        assertTrue(state.groupsList.none { it.flash })
    }

    @Test
    fun highlightEndsWithTheConnection() {
        send { highlightBuilder.addTargetsBuilder().patchId = 1 }
        assertEquals(listOf(255, 255, 255, 255), (1..4).map { dmx(0, it) })
        b.onDisconnected()
        assertEquals(listOf(0, 0, 0, 0), (1..4).map { dmx(0, it) })
    }

    @Test
    fun aNewGuiGetsEverythingBack() {
        val cues = list(
            value(1, "Red", 0.3f) { source = "COLOR.8"; effectBuilder.setWave(1).setSize(0.5f).setBeats(4f).setPhase(0.25f) },
            value(1, "Dimmer", 1f),
        )
        send { putCueList = cues }
        send { setConsoleDataBuilder.data = ByteString.copyFromUtf8("Gruppen") }
        send { setTempoBuilder.bpm = 133 }
        hold(2, "Blue", 0.7f) { source = "COLOR.1" }
        val s = session()
        assertEquals(listOf(cues), s.cueListsList)
        assertEquals("Gruppen", s.consoleData.toStringUtf8())
        assertEquals(listOf(value(2, "Blue", 0.7f) { override = true; source = "COLOR.1" }), s.programmerList)
        assertEquals("Test", s.showName)
        assertFalse(s.canSave)
        assertEquals(133, b.initialMessages().single { it.hasMasterState() }.masterState.bpm)
    }

    @Test
    fun theShowKeepsListsTempoAndConsoleDataThroughAFile() {
        send { putCueList = list(value(1, "Red", 1f)) }
        send { setConsoleDataBuilder.data = ByteString.copyFromUtf8("x") }
        send { setTempoBuilder.bpm = 90 }
        val saved = b.currentShow()
        validateShow(saved)
        val again = GuiBridge(ValueEngine(ShowBuilder().apply { load(saved) }.getShow()), out)
        assertEquals(saved, again.currentShow())
        assertEquals(session().cueListsList, again.initialMessages().single { it.hasSession() }.session.cueListsList)
    }

    @Test
    fun onlyRealEditsCountAsChanges() {
        val same = list(value(1, "Red", 1f))
        send { putCueList = same }
        val first = b.showRevision
        assertNotEquals(0, first)
        send { putCueList = same }
        send { setConsoleDataBuilder.data = ByteString.EMPTY }
        send { setTempoBuilder.bpm = 120 }
        send { setListLevelBuilder.setCueListId(1).level = 0.5f }
        assertEquals(first, b.showRevision)
    }

    @Test
    fun invalidListsAreRejectedAsAWhole() {
        val ok = list(value(1, "Red", 1f))
        val twice = ok.toBuilder().addCues(ok.getCues(0)).build()                 // zweimal dieselbe Nummer
        val loud = list(value(1, "Red", 1.5f))
        for (broken in listOf(ok.toBuilder().setId(0).build(), twice, loud, list(value(1, "Red", 1f), fade = -1))) send { putCueList = broken }
        assertEquals(4, b.stats.commandsRejected)
        assertEquals(0, session().cueListsCount)
    }

    @Test
    fun theStateOfAListArrivesOncePerStep() {
        fun states() = b.takeUpdates().filter { it.hasPlaybackState() }.map { it.playbackState }
        send { putCueList = list(value(1, "Dimmer", 1f), fade = 1000) }
        states()
        play(PlaybackCommand.Action.GO)
        now = 300_000_000
        b.tick()
        states().single().let { assertEquals(listOf(1500, 300, 1000), listOf(it.current, it.elapsedMs, it.fadeMs)) }
        now = 600_000_000
        b.tick()
        assertEquals(0, states().size)
        play(PlaybackCommand.Action.PAUSE)
        assertTrue(states().single().paused)
        play(PlaybackCommand.Action.RESUME)
        play(PlaybackCommand.Action.RELEASE, fade = 500)
        states().single().let { assertTrue(it.releasing); assertEquals(0, it.current) }
        now = 1_200_000_000
        b.tick()
        states().single().let { assertFalse(it.releasing || it.running) }
    }

    @Test
    fun aDeletedRunningListFadesOutAndIsGoneFromTheShow() {
        send { putCueList = list(value(1, "Dimmer", 1f)) }
        play(PlaybackCommand.Action.GO)
        send { deleteCueListBuilder.cueListId = 1 }
        assertEquals(0, session().cueListsCount)
        now = 500_000_000
        b.tick()
        assertEquals(128, dmx(0, 1))
        now = 1_000_000_000
        b.tick()
        assertEquals(0, dmx(0, 1))
    }

    // ------------------------------------------------------------------ Patch

    private fun patch() = session().patch
    private fun patch(change: MutableList<PatchData>.() -> Unit) = send { setPatchBuilder.addAllPatch(patch().patchList.toMutableList().apply(change)) }
    private fun answer(): List<MasterToGui> = b.takeUpdates().filter { it.hasPatchResult() || it.hasShowView() }

    @Test
    fun aMovedFixtureLeavesItsOldUniverseDark() {
        hold(2, "Red", 1f)
        assertEquals(255, dmx(1, 10))
        patch { this[1] = this[1].toBuilder().setUniverse(1).setAddress(100).build() }
        assertEquals(0, dmx(1, 10))
        assertEquals(255, dmx(0, 100))
        val (view, result) = answer()
        assertEquals(100, view.showView.getFixtures(1).address)
        assertEquals("", result.patchResult.error)
    }

    @Test
    fun aBuiltInTypeMovesIntoTheShowWithItsId() {
        val spot = patch().typesList.last { it.name == "Spot" }
        patch { add(PatchData.newBuilder().setId(patch().nextId).setNumber(7).setName("Spot 1").setTypeId(spot.id).setUniverse(3).setAddress(1).build()) }
        assertEquals("", answer().last().patchResult.error)
        assertTrue(b.currentShow().fixtureTypesList.any { it.id == spot.id && it.librarySource == GenericFixtures.SOURCE })
        assertEquals(1, patch().typesList.count { it.id == spot.id })
        assertEquals(128, dmx(2, 1), "Pan steht in der Mitte")
        hold(3, "Dimmer", 1f)
        assertEquals(255, dmx(2, 5))
    }

    @Test
    fun aRemovedIdIsNeverGivenOutAgain() {
        hold(2, "Red", 1f)
        patch { removeLast() }
        assertEquals(3, patch().nextId)
        assertEquals(0, session().programmerCount)
        assertEquals(1, b.currentShow().patchCount)
    }

    @Test
    fun anImpossiblePatchChangesNothingAndSaysWhy() {
        val before = b.currentShow()
        patch { this[1] = this[1].toBuilder().setUniverse(1).setAddress(2).build() }
        val result = answer().single().patchResult
        assertTrue(result.error.isNotEmpty())
        assertEquals(before.patchList.map { it.address }, result.patch.patchList.map { it.address })
        assertEquals(before, b.currentShow())
        patch { this[1] = this[1].toBuilder().setTypeId(77).build() }
        assertTrue(answer().single().patchResult.error.isNotEmpty())
    }

    @Test
    fun aRunningListSurvivesARemovedFixture() {
        send { putCueList = list(value(1, "Dimmer", 1f), value(2, "Red", 1f), fade = 1000) }
        play(PlaybackCommand.Action.GO)
        patch { removeLast() }
        now = 1_000_000_000
        b.tick()
        assertEquals(255, dmx(0, 1))
        assertEquals(2, b.currentShow().getCueLists(0).getCues(0).valuesCount, "der Cue merkt sich das Fixture für Rückgängig")
        validateShow(b.currentShow())
    }

    @Test
    fun genericFixturesAreValidAndDistinct() {
        validateShow(b.currentShow().toBuilder().clearPatch().clearFixtureTypes().addAllFixtureTypes(GenericFixtures.types).build())
        assertEquals(GenericFixtures.types.size, GenericFixtures.types.map { it.name to it.modeName }.distinct().size)
        assertTrue(GenericFixtures.types.all { t -> t.channelsList.none { it.attribute == Attribute.ATTRIBUTE_UNSPECIFIED } })
    }

    // ------------------------------------------------------------------ Stücke

    @Test
    fun aLongCommandArrivesInFragments() {
        val whole = GuiToMaster.newBuilder().apply { setConsoleDataBuilder.data = ByteString.copyFrom(ByteArray(1000) { it.toByte() }) }.build()
        val bytes = whole.toByteString()
        fun part(from: Int, to: Int) = GuiToMaster.newBuilder()
            .apply { fragmentBuilder.setData(bytes.substring(from, to)).last = to == bytes.size() }.build().toByteArray()
        val reader = CommandReader()
        assertNull(reader.read(part(0, 400)))
        assertNull(reader.read(part(400, 900)))
        assertEquals(whole, reader.read(part(900, bytes.size())))

        val other = GuiToMaster.newBuilder().apply { saveShowBuilder }.build()
        assertNull(reader.read(part(0, 400)))
        assertEquals(other, reader.read(other.toByteArray()), "eine ganze Nachricht verwirft den angefangenen Rest")
        assertNull(reader.read(part(900, bytes.size())))
        assertNull(reader.read(byteArrayOf(-1)))
    }

    @Test
    fun fragmentsJoinToTheSameMessage() {
        val m = MasterToGui.newBuilder().apply { sessionBuilder.consoleData = ByteString.copyFrom(ByteArray(777)) }.build()
        val parts = payloadsOf(m, maxBytes = 100)
        assertTrue(parts.all { it.size <= 100 })
        val joined = parts.map { MasterToGui.parseFrom(it).fragment.data }.fold(ByteString.EMPTY, ByteString::concat)
        assertContentEquals(m.toByteArray(), joined.toByteArray())
        assertEquals(1, payloadsOf(m).size)
    }
}
