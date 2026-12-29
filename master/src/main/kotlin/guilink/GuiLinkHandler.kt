package archx.master.guilink

import archx.guilink.proto.GuiToMaster
import archx.guilink.proto.MasterToGui

/**
 * Hilfe (fertig): Schnittstelle zwischen [GuiLinkServer] (Sockets) und der Logik ([GuiBridge]).
 * Dadurch lässt sich der Server ohne Master testen und die Logik ohne Sockets.
 * Alle Methoden werden aus dem Netzwerk-Thread des Servers aufgerufen.
 */
interface GuiLinkHandler {
    /** Wird direkt nach jedem Verbinden gesendet: der komplette aktuelle Stand. */
    fun initialView(): MasterToGui

    /** Was direkt nach dem Verbinden gesendet wird, die Sicht zuerst. */
    fun initialMessages(): List<MasterToGui> = listOf(initialView())

    /** Wird für jeden lesbaren Befehl aufgerufen (Befehle ohne gesetztes oneof kommen nicht an). */
    fun onCommand(command: GuiToMaster)

    /** Die GUI ist weg, und keine neue hat sie ersetzt. */
    fun onDisconnected() {}
}
