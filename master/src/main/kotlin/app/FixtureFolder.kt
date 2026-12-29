package archx.master.app

import dev.archx.schema.FixtureType
import dev.archx.schema.Showfile
import patchbuilding.validateShow

/** Unter dieser Nummer liegen die Typen der Shows und die eingebauten. */
private const val FIRST_LIBRARY_ID = 2_000_000
private const val LIBRARY_IDS = 2_000_000_000

/** Eine große Bibliothek hat Tausende Dateien. */
private const val READ_TIMEOUT_MS = 120_000L

/**
 * Liest die Gerätetypen aus [dir]. Wie bei den Shows fasst der Master die Dateien nicht selbst an: [reader] gibt sie als
 * rohe Showfile-Bytes aus.
 * @throws java.io.IOException wenn das nicht gelingt.
 */
fun readFixtures(reader: String, dir: String): List<FixtureType> {
    val result = runProgram(listOf(reader, dir), timeoutMs = READ_TIMEOUT_MS)
    val types = usableTypes(Showfile.parseFrom(result.output).fixtureTypesList)
    val skipped = result.remarks.lines().filter { it.isNotBlank() }
    println("Gerätebibliothek: ${types.size} Modes" + if (skipped.isEmpty()) "" else ", ${skipped.size} nicht lesbar, zum Beispiel ${skipped.first()}")
    return types
}

/**
 * Gibt jedem Typ eine Nummer aus seinem Schlüssel. So behält ein Gerät sie auch, wenn die Bibliothek wächst, und eine Show,
 * die es schon enthält, bekommt es nicht noch einmal. Typen, mit denen keine Show gültig wäre, fallen weg.
 */
internal fun usableTypes(types: List<FixtureType>): List<FixtureType> {
    val taken = HashSet<Int>()
    return types.distinctBy { it.librarySource to it.libraryKey }.filter(::isValid).map { type ->
        var id = Math.floorMod("${type.librarySource}/${type.libraryKey}".hashCode(), LIBRARY_IDS)
        while (!taken.add(id)) id = (id + 1) % LIBRARY_IDS
        type.toBuilder().setId(FIRST_LIBRARY_ID + id).build()
    }
}

private fun isValid(type: FixtureType): Boolean = type.channelsCount + type.subFixturesCount > 0 && type.channelCount in 1..512 &&
    runCatching { validateShow(Showfile.newBuilder().addFixtureTypes(type).build()) }.isSuccess
