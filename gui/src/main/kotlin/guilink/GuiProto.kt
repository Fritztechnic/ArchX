package archx.gui.guilink

import archx.guilink.proto.GuiToMaster
import archx.guilink.proto.MasterToGui
import archx.guilink.proto.guiToMaster
import archx.guilink.proto.setValue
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
    fun serialize(command: GuiCommand): ByteArray {
        // TODO: when (command) { is GuiCommand.SetValue -> GuiToMaster ... setValue { ... } }
       var out =  when (command) {
           is GuiCommand.SetValue -> guiToMaster{
               setValue = setValue {
                   patchId = command.patchId
                   attribute = command.attribute
                   value = command.value
               }
           }
       }.toByteArray()

        return out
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
                val fixtures = proto.showView.fixturesList.map { f ->
                    FixtureView(
                        patchId = f.patchId,
                        name = f.name,
                        universe = f.universe,
                        address = f.address,
                        attributes = f.attributesList.map { a ->
                            AttributeView(name = a.name, value = a.value)
                        },
                    )
                }
                MasterEvent.ShowView(fixtures)
            }

            MasterToGui.MsgCase.VALUE_CHANGED -> {
                val vc = proto.valueChanged
                MasterEvent.ValueChanged(
                    patchId = vc.patchId,
                    attribute = vc.attribute,
                    value = vc.value,
                )
            }

            // Nachrichten eines neueren Masters kennt die GUI (noch) nicht.
            else -> null
        }
    }
}
