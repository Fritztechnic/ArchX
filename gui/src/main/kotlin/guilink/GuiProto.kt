package archx.gui.guilink

import archx.guilink.proto.GuiToMaster
import archx.guilink.proto.MasterToGui
import archx.guilink.proto.PlaybackCommand
import archx.guilink.proto.SetValue
import archx.guilink.proto.ShowRequest
import archx.guilink.proto.cueData
import archx.guilink.proto.cueListData
import archx.guilink.proto.deleteCueList
import archx.guilink.proto.effect
import archx.guilink.proto.fragment
import archx.guilink.proto.groupMaster
import archx.guilink.proto.guiToMaster
import archx.guilink.proto.highlight
import archx.guilink.proto.listShows
import archx.guilink.proto.outputSettings
import archx.guilink.proto.patchData
import archx.guilink.proto.playbackCommand
import archx.guilink.proto.releaseValue
import archx.guilink.proto.saveShow
import archx.guilink.proto.setConsoleData
import archx.guilink.proto.setGroupMasters
import archx.guilink.proto.setListLevel
import archx.guilink.proto.setMaster
import archx.guilink.proto.setPatch
import archx.guilink.proto.setTempo
import archx.guilink.proto.setValue
import archx.guilink.proto.showRequest
import archx.guilink.proto.targetRef
import com.google.protobuf.ByteString
import com.google.protobuf.InvalidProtocolBufferException

/**
 * Übersetzt zwischen den Datenklassen aus GuiMessages.kt und schema/gui_link.proto.
 *
 * TODO: gui_link.proto ist im Gradle-Build schon eingebunden (build.gradle.kts). Hier den
 *       GENERIERTEN Code verwenden (archx.guilink.proto.*, Kotlin-DSL oder Java-Builder), keine
 *       handgeschriebene Kodierung im Produktcode (ADR 0003).
 */
object GuiProto {
    /**
     * Serialisiert einen Befehl als `GuiToMaster` (kanonisch proto3: Standardwerte weglassen
     * macht protobuf von selbst).
     */
    fun serialize(command: GuiCommand): ByteArray = messageOf(command).toByteArray()

    private fun messageOf(c: GuiCommand): GuiToMaster = guiToMaster {
        when (c) {
            is GuiCommand.SetValue -> setValue = valueOf(ValueData(Target(c.patchId, c.cell), c.attribute, c.value, c.effect, c.source), c.override)
            is GuiCommand.ReleaseValue -> releaseValue = releaseValue { patchId = c.patchId; attribute = c.attribute; cell = c.cell }
            is GuiCommand.SetMaster -> setMaster = setMaster { grandMaster = c.level; blackout = c.blackout }
            is GuiCommand.SetGroupMasters -> setGroupMasters = setGroupMasters {
                groups += c.groups.map { g -> groupMaster { name = g.name; level = g.level; flash = g.flash; targets += g.targets.map(::refOf) } }
            }
            is GuiCommand.Highlight -> highlight = highlight { targets += c.targets.map(::refOf) }
            is GuiCommand.SetTempo -> setTempo = setTempo { bpm = c.bpm }
            is GuiCommand.Play -> playback = playbackCommand { cueListId = c.list; action = PlaybackCommand.Action.valueOf(c.action.name); cueNumber = c.cue; fadeMs = c.fadeMs }
            is GuiCommand.SetListLevel -> setListLevel = setListLevel { cueListId = c.list; level = c.level }
            is GuiCommand.PutCueList -> putCueList = listOf(c.list)
            is GuiCommand.DeleteCueList -> deleteCueList = deleteCueList { cueListId = c.list }
            is GuiCommand.SetConsoleData -> setConsoleData = setConsoleData { data = ByteString.copyFromUtf8(c.text) }
            is GuiCommand.SetPatch -> setPatch = setPatch {
                patch += c.patch.map { p ->
                    patchData {
                        id = p.id; number = p.number; name = p.name; typeId = p.typeId; universe = p.universe; address = p.address
                        virtualDimmer = p.virtualDimmer; invertPan = p.invertPan; invertTilt = p.invertTilt
                    }
                }
            }
            is GuiCommand.SetOutput -> setOutput = outputSettings {
                protocol = archx.guilink.proto.OutputSettings.Protocol.valueOf(c.settings.protocol.name)
                targetIp = c.settings.target; interfaceIp = c.settings.card; priority = c.settings.priority
            }
            GuiCommand.SaveShow -> saveShow = saveShow {}
            GuiCommand.ListShows -> listShows = listShows {}
            is GuiCommand.ShowRequest -> showRequest = showRequest { action = ShowRequest.Action.valueOf(c.action.name); name = c.name; saveFirst = c.saveFirst }
        }
    }

    /** Teilt lange Nachrichten in Stücke, die je in einen Rahmen passen. Sie müssen direkt hintereinander gesendet werden. */
    fun split(message: ByteArray, maxBytes: Int = FrameCodec.MAX_PAYLOAD_SIZE): List<ByteArray> {
        if (message.size <= maxBytes) return listOf(message)
        val step = maxBytes - 32   // Platz für Hülle und Längenangaben
        return (message.indices step step).map { from ->
            val size = minOf(step, message.size - from)
            guiToMaster { fragment = fragment { data = ByteString.copyFrom(message, from, size); last = from + size == message.size } }.toByteArray()
        }
    }

    private fun refOf(t: Target) = targetRef { patchId = t.patchId; cell = t.cell }

    private fun valueOf(v: ValueData, override: Boolean = false) = setValue {
        patchId = v.target.patchId; cell = v.target.cell; attribute = v.attribute; value = v.value; source = v.source
        this.override = override
        v.effect?.let { e -> effect = effect { wave = e.wave; size = e.size; beats = e.beats; phase = e.phase } }
    }

    private fun listOf(l: CueListData) = cueListData {
        id = l.id; name = l.name; slot = l.slot; color = l.color; loop = l.loop
        cues += l.cues.map { c ->
            cueData {
                id = c.id; number = c.number; name = c.name; fadeMs = c.fadeMs; delayMs = c.delayMs
                c.followMs?.let { followMs = it }
                values += c.values.map { valueOf(it) }
            }
        }
    }

    /**
     * Liest eine `MasterToGui`-Nachricht.
     *  - kaputte Bytes (abgeschnitten, ungültiger Tag) -> null
     *  - gültig, aber kein oneof-Feld gesetzt (leere Nachricht) -> null
     *  - unbekannte Felder werden von protobuf ignoriert
     */
    fun parse(payload: ByteArray): MasterEvent? {
        // TODO: MasterToGui.parseFrom(payload) in try/catch (InvalidProtocolBufferException -> null);
        //       dann msgCase auswerten (SHOW_VIEW, VALUE_CHANGED, MSG_NOT_SET -> null).
        val proto = try {
            MasterToGui.parseFrom(payload)
        }catch(_: InvalidProtocolBufferException){
            return null
        }

        return when(proto.msgCase) {
            MasterToGui.MsgCase.SHOW_VIEW -> {
                MasterEvent.ShowView(proto.showView.fixturesList.map(::fixtureOf))
            }

            MasterToGui.MsgCase.VALUE_CHANGED -> {
                val vc = proto.valueChanged
                MasterEvent.ValueChanged(
                    patchId = vc.patchId,
                    attribute = vc.attribute,
                    value = vc.value,
                    cell = vc.cell,
                )
            }

            MasterToGui.MsgCase.MASTER_STATE -> proto.masterState.let { m ->
                MasterEvent.MasterState(m.grandMaster, m.blackout, m.groupsList.map { g -> GroupMasterData(g.name, g.level, g.flash, g.targetsList.map { Target(it.patchId, it.cell) }) }, m.bpm)
            }

            MasterToGui.MsgCase.SESSION -> proto.session.let { s ->
                MasterEvent.Session(s.showName, s.canSave, s.consoleData.toStringUtf8(), s.cueListsList.map(::cueListOf), s.programmerList.map(::valueOf), patchOf(s.patch))
            }

            MasterToGui.MsgCase.PLAYBACK_STATE -> proto.playbackState.let { p ->
                MasterEvent.PlaybackState(p.cueListId, p.current, p.elapsedMs, p.delayMs, p.fadeMs, p.paused, p.releasing, p.level)
            }

            MasterToGui.MsgCase.SHOW_SAVED -> MasterEvent.ShowSaved(proto.showSaved.error)
            MasterToGui.MsgCase.PATCH_RESULT -> MasterEvent.PatchResult(proto.patchResult.error, patchOf(proto.patchResult.patch))

            MasterToGui.MsgCase.SHOW_LIST -> proto.showList.let { MasterEvent.ShowList(it.available, it.namesList.toList(), it.current, it.unsaved) }
            MasterToGui.MsgCase.SHOW_OPENED -> proto.showOpened.let { o ->
                ShowAction.entries.firstOrNull { it.name == o.action.name }?.let { MasterEvent.ShowOpened(it, o.name, o.error) }
            }
            MasterToGui.MsgCase.FIXTURE_LIBRARY -> MasterEvent.FixtureLibrary(proto.fixtureLibrary.typesList.map(::typeOf))

            MasterToGui.MsgCase.OUTPUT_STATE -> proto.outputState.let { o ->
                MasterEvent.OutputState(o.connected, if (o.hasSettings()) outputOf(o.settings) else null, o.error, o.failing, o.cardsList.map { NetworkCard(it.name, it.address, it.broadcast) })
            }

            // Fortsetzungen und Stücke setzt der ShowViewAssembler zusammen; alles Weitere kennt die GUI nicht.
            else -> null
        }
    }

    internal fun fixtureOf(f: archx.guilink.proto.FixtureView) = FixtureView(
        patchId = f.patchId,
        name = f.name,
        universe = f.universe,
        address = f.address,
        attributes = f.attributesList.map { a -> AttributeView(name = a.name, value = a.value) },
        cells = f.cellsList.map { c -> CellView(c.index, c.name, c.attributesList.map { a -> AttributeView(a.name, a.value) }) },
        channelCount = f.channelCount,
    )

    private fun valueOf(v: SetValue) = ValueData(
        Target(v.patchId, v.cell), v.attribute, v.value, if (v.hasEffect()) v.effect.let { EffectData(it.wave, it.size, it.beats, it.phase) } else null, v.source,
    )

    private fun cueListOf(l: archx.guilink.proto.CueListData) = CueListData(l.id, l.name, l.slot, l.color, l.loop, l.cuesList.map { c ->
        CueData(c.id, c.number, c.name, c.fadeMs, c.delayMs, if (c.hasFollowMs()) c.followMs else null, c.valuesList.map(::valueOf))
    })

    private fun patchOf(p: archx.guilink.proto.PatchView) = PatchView(
        p.patchList.map { PatchData(it.id, it.number, it.name, it.typeId, it.universe, it.address, it.virtualDimmer, it.invertPan, it.invertTilt) },
        p.typesList.map(::typeOf),
        p.nextId,
    )

    /** Null bei einem Protokoll, das erst eine neuere Fassung kennt. */
    private fun outputOf(s: archx.guilink.proto.OutputSettings) =
        OutputProtocol.entries.firstOrNull { it.name == s.protocol.name }?.let { OutputSettings(it, s.targetIp, s.interfaceIp, s.priority) }

    private fun typeOf(t: archx.guilink.proto.FixtureTypeView) = FixtureTypeView(t.id, t.manufacturer, t.name, t.mode, t.channelCount, t.attributesList.toList())
}
