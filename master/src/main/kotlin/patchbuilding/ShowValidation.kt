// Validates fixture channel layouts, patch IDs, and DMX address assignments.
package patchbuilding

import dev.archx.schema.CueList
import dev.archx.schema.Effect
import dev.archx.schema.PatchEntry
import dev.archx.schema.Showfile


// Checks that the show and its patch assignments are internally consistent.
// Throws IllegalArgumentException with a diagnostic when a rule is violated.
// Returns normally when the show is valid.



/** Highest one-based universe; Art-Net has 15 bits for the zero-based number. */
const val MAX_SHOW_UNIVERSE = 32_768

fun validateShow(show: Showfile) {
    val fixtureTypesList = show.fixtureTypesList
    val patchList = show.patchList
    val typesById = show.fixtureTypesList.associateBy { it.id }


    for (fixture in fixtureTypesList) {
        for (channel in fixture.channelsList) {
            // Channel offsets are one-based.
            if (channel.offset <= 0) {
                throw IllegalArgumentException("channel Offset cant be smaller than One. Found at:${channel.name} with Offset: ${channel.offset} at Fixture: ${fixture.name}")
            }
            // Reject coarse offsets beyond the fixture channel count.
            if (channel.offset > fixture.channelCount) {
                throw IllegalArgumentException("channel Offset cant be bigger than the Channel count. Found at: ${channel.name} with Offset: ${channel.offset} at Fixture: ${fixture.name}")
            }
            // Reject fine offsets beyond the fixture channel count.
            if (channel.fineOffset > fixture.channelCount) {
                throw IllegalArgumentException("channel fine Offset cant be bigger than the Channel count. Found at: ${channel.name} with Offset: ${channel.fineOffset} at Fixture: ${fixture.name}")
            }
            // A channel cannot use the same coarse and fine offset.
            if (channel.fineOffset == channel.offset) {
                throw IllegalArgumentException("fine offset can not be the same as offset. Found at: ${channel.name} with Offset: ${channel.offset} and fine offset: ${channel.fineOffset}")
            }

        }


        // Shared and cell channels must not reuse offsets.
        val allChannels = fixture.channelsList + fixture.subFixturesList.flatMap { it.channelsList }
        val seen = mutableSetOf<Int>()
        for (n in allChannels) {
            if (seen.contains(n.offset)) {
                throw IllegalArgumentException("Duplicate shared channel offsets are not allowed. Found at ${n.name +", "+ fixture.name} with Value ${n.offset}")
            } else if (n.fineOffset > 0 && seen.contains(n.fineOffset)) {
                throw IllegalArgumentException("Duplicate shared channels fine offsets are not allowed. Found at ${n.name +", "+ fixture.name} with Value ${n.fineOffset}")
            } else {
                seen.add(n.offset);
                if (n.fineOffset > 0){
                    seen.add(n.fineOffset);
                }
            }
        }


        val seenCells = mutableSetOf<Int>()
        for (cell in fixture.subFixturesList){
            // Index zero stands for the shared channels.
            require(cell.index >= 1) { "Cell index ${cell.index} of ${cell.name}, ${fixture.name} must be at least 1" }
            // Cell indexes must be unique within a fixture type.
            if (seenCells.contains(cell.index)){
                throw IllegalArgumentException("Duplicate cell Indexes are not allowed. Found at ${cell.name} with Value ${cell.index}")
            }
            else{
                seenCells.add(cell.index);
            }


        }

        // Apply the general channel offset checks to every channel.
        for (channel in allChannels) {
            val where = "${channel.name} of ${fixture.name}"
            require(channel.offset in 1..fixture.channelCount) {
                "Channel offset ${channel.offset} of $where must be within 1..${fixture.channelCount}"
            }
            require(channel.fineOffset in 0..fixture.channelCount) {
                "Channel fine offset ${channel.fineOffset} of $where must be within 0..${fixture.channelCount}"
            }
            require(channel.fineOffset != channel.offset) {
                "Channel fine offset of $where must differ from its offset ${channel.offset}"
            }
        }



    }


    // Fixture types must occupy at least one channel.
    for (fixture in fixtureTypesList) {
        if (fixture.channelCount <= 0){
            throw IllegalArgumentException("Invalid fixtures channelCount: ${fixture.channelCount}")
        }
    }

    // Every patch must reference a known fixture type.
    for (patch in patchList){
        if (typesById[patch.fixtureTypeId] == null){
            throw IllegalArgumentException("Unknown Fixture Type Id. Found at ${patch.id} with Fixture Type Id ${patch.fixtureTypeId}")
        }
    }

    // Patch IDs must be unique throughout the show.
    val patchById = HashMap<Int, PatchEntry>()
    for (patch in patchList) {
        val first = patchById.putIfAbsent(patch.id, patch) ?: continue
        throw IllegalArgumentException("Duplicate Patch IDs not allowed. Found at ${first.name} and ${patch.name} with Id ${patch.id}")
    }

    // Fixture type IDs must be unique throughout the show.
    for(i in 0..fixtureTypesList.lastIndex) {
        for (j in 1..fixtureTypesList.lastIndex) {
            if(j == i){
                continue
            }
            if(fixtureTypesList[i].id == fixtureTypesList[j].id){
                throw IllegalArgumentException("Double Fixture Type Ids found: Type: "+ fixtureTypesList[i].id +" exists Multiple Times")
            }
        }
    }





    // Universe and address zero together mean unpatched; the fixture stays in the show without output.
    val placed = patchList.filterNot { it.universe == 0 && it.address == 0 }

    // Universes are one-based.
    for(patch in placed) {
        if(patch.universe !in 1..MAX_SHOW_UNIVERSE) {
            throw IllegalArgumentException("Invalid patch universe: ${patch.universe} for Patch ${patch.id}")
        }
    }





    // DMX addresses are one-based.
    for(patch in placed) {
        if(patch.address <= 0) {
            throw IllegalArgumentException("Invalid patch address: ${patch.address} for Patch ${patch.id}")
        }
    }





    // Each fixture must fit within the 512 addresses of its universe.
    for (patch in placed) {
        val type = typesById[patch.fixtureTypeId]
            ?: throw IllegalArgumentException("Unknown type ID ${patch.fixtureTypeId} at  Patch ${patch.id}")
        // Checked one by one: the sum of two huge numbers would overflow and look valid.
        if(patch.address > 512 || type.channelCount > 512 || patch.address + type.channelCount - 1 > 512){
            throw IllegalArgumentException("Patch ${patch.id} address would overextend this Universes Limits")
        }
    }





    // Patches in the same universe must not overlap. Sorted by address, only the running end matters.
    for (patches in placed.groupBy { it.universe }.values) {
        var last: PatchEntry? = null
        var end = 0
        for (patch in patches.sortedBy { it.address }) {
            if (last != null && patch.address <= end) {
                throw IllegalArgumentException("Addresses of Patches ${last.id} and ${patch.id} are Overlapping")
            }
            last = patch
            end = patch.address + typesById.getValue(patch.fixtureTypeId).channelCount - 1
        }
    }

    validateCueLists(show.cueListsList)
}

/** Checked everywhere an effect enters the master: a cycle without length would divide by zero. */
fun isUsable(effect: Effect): Boolean =
    effect.size in 0f..1f && effect.beats > 0f && effect.beats.isFinite() && effect.phase.isFinite()

/** Cues may name fixtures that no longer exist: removing one must not make the whole show unloadable. */
private fun validateCueLists(lists: List<CueList>) {
    require(lists.all { it.id >= 1 }) { "Cue list IDs must be at least 1" }
    require(lists.distinctBy { it.id }.size == lists.size) { "Cue list IDs must be unique" }
    for (list in lists) {
        for ((before, cue) in list.cuesList.zipWithNext()) {
            require(before.number < cue.number) {
                "Cues of list ${list.id} must ascend, but ${cue.number} follows ${before.number}"
            }
        }
        for (cue in list.cuesList) {
            require(cue.number >= 1) { "Cue numbers of list ${list.id} must be at least 1" }
            require(cue.fadeMs >= 0 && cue.delayMs >= 0 && cue.followMs >= 0) { "Times of cue ${cue.number} are out of range" }
            require(cue.valuesList.all { it.value in 0f..1f }) { "Values of cue ${cue.number} must be within 0..1" }
            require(cue.valuesList.none { it.hasEffect() && !isUsable(it.effect) }) { "Effects of cue ${cue.number} are out of range" }
        }
    }
}
