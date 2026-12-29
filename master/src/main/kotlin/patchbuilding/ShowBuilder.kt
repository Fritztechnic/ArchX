// Builds, validates, and loads editable show data from Protobuf records.
package patchbuilding

import com.google.protobuf.ByteString
import dev.archx.schema.CueList
import dev.archx.schema.FixtureType
import dev.archx.schema.PatchEntry
import dev.archx.schema.Showfile
import dev.archx.schema.SubFixtureSettings
import dev.archx.schema.copy
import dev.archx.schema.showfile

open class ShowBuilder(private var showName: String = "Neue Show"): PatchBuilderHelper() {
    val fixtureTypesList = mutableListOf<FixtureType>();
    val patchList = mutableListOf<PatchEntry>();
    private val cueLists = mutableListOf<CueList>()
    private var bpm = 0
    private var consoleData = ByteString.EMPTY
    var typeIdCounter = 1
    var patchIdCounter = 1



    fun addFixtureType(type: FixtureType): Int {
        if (type.libraryKey.isNotEmpty()) {
            val existing = fixtureTypesList.find {
                it.librarySource == type.librarySource && it.libraryKey == type.libraryKey
            }
            if (existing != null) return existing.id
        }
        // Types without a library key are the same when everything except the ID matches.
        val same = fixtureTypesList.find { it.copy { id = type.id } == type }
        if (same != null) return same.id
        val newId = typeIdCounter++
        fixtureTypesList += type.copy { id = newId }   // Copy the fixture type with its newly allocated ID.
        return newId
    }

    fun patchFixture(
        patchName: String,
        patchNumber: Int,
        type: FixtureType,
        patchUniverse: Int,
        patchAddress: Int,
        vDimmer: Boolean = false,
        panInvert: Boolean = false,
        tiltInvert: Boolean = false,
        subSettings: List<SubFixtureSettings> = emptyList()
    ): PatchEntry {
        // Universe and address zero are reserved to mean unpatched; valid patches are checked below.
        require(patchUniverse >= 1) { "Das Universum muss ab 1 gezählt werden" }
        require(patchAddress in 1..512) { "Die Adresse muss zwischen 1 und 512 liegen" }
        require(patchAddress + type.channelCount - 1 <= 512) {
                "Das Fixture ragt über Kanal 512 hinaus"
        }
        val last = patchAddress + type.channelCount - 1
        val taken = patchList.find { other ->
            other.universe == patchUniverse && other.address <= last && patchAddress <= lastAddressOf(other)
        }
        require(taken == null) { "Adresse $patchUniverse.$patchAddress ist schon durch \"${taken?.name}\" belegt" }

        val typeId = addFixtureType(type)
        val entry = buildPatchEntry(
            patchName, patchIdCounter++, patchNumber, typeId,
            patchUniverse, patchAddress, vDimmer, panInvert, tiltInvert, subSettings
        )
        patchList += entry
        return entry
    }

    private fun lastAddressOf(patch: PatchEntry): Int =
        patch.address + fixtureTypesList.first { it.id == patch.fixtureTypeId }.channelCount - 1

    fun build(showName: String): Showfile = showfile {
        name = showName
        fixtureTypes += fixtureTypesList
        patch += patchList
        cueLists += this@ShowBuilder.cueLists
        bpm = this@ShowBuilder.bpm
        consoleData = this@ShowBuilder.consoleData
        nextPatchId = patchIdCounter     // The builder counter intentionally has a different name from the schema field.
    }

    fun load(show: Showfile) {
            validateShow(show)
            fixtureTypesList.clear()
            patchList.clear()
            fixtureTypesList += show.fixtureTypesList
            patchList += show.patchList
            cueLists.clear()
            cueLists += show.cueListsList
            bpm = show.bpm
            consoleData = show.consoleData
            typeIdCounter = (show.fixtureTypesList.maxOfOrNull { it.id } ?: 0) + 1
            patchIdCounter = maxOf(show.nextPatchId, (show.patchList.maxOfOrNull { it.id } ?: 0) + 1)
            showName = show.name


    }




    fun getShow(): Showfile {
        return build(showName)
    }

    fun getPatch(): List<PatchEntry> {
        return patchList.toList()
    }

    fun getfixtureTypes(): List<FixtureType> {
        return fixtureTypesList.toList()
    }

}
