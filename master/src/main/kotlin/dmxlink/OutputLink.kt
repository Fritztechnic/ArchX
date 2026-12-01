package archx.master.dmxlink

/**
 * Hilfe (fertig): Ausgabeleitung des Masters für fertige DMX-Rahmen.
 *
 * Heute hängt dahinter der [DmxLinkClient] (direkte Leitung, Zwischenschritt von Phase 2):
 * `OutputLink { u, d -> client.sendFrame(u, d) }`. In Phase 3 steht dahinter die Leitung zum
 * Divider/Assembler. Nichts darüber (GuiBridge, ValueEngine) muss dafür geändert werden.
 *
 * [universe] ist die Nummer auf der LEITUNG (nullbasiert, 0..32767), nicht die Show-Nummer.
 * Muss schnell zurückkehren und darf nicht blockieren.
 */
fun interface OutputLink {
    fun sendFrame(universe: Int, data: ByteArray)
}
