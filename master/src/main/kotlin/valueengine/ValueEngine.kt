// Resolves values from multiple sources into complete DMX universe frames.
package dev.archx.master

import patchbuilding.ShowBuilder
import patchbuilding.validateShow
import dev.archx.schema.Attribute
import dev.archx.schema.ChannelDef
import dev.archx.schema.PatchEntry
import dev.archx.schema.Precedence
import dev.archx.schema.Showfile

/**
 * Computes DMX frames from a show and the values supplied by control sources.
 * Values range from 0.0 to 1.0; targets are identified by patch, cell, and attribute.
 * Cell 0 refers to shared fixture channels; positive cells use SubFixtureDef.index.
 */
class ValueEngine(show: Showfile) {
    var show: Showfile = show
        private set
    private var typesById = show.fixtureTypesList.associateBy { it.id }
    private var patchesById = show.patchList.associateBy { it.id }
    private var patchesByUniverse = byUniverse(show)
    private var updateCounter = 0L

    /** Scales the light of every fixture, 0.0..1.0; position, gobo, and other attributes stay as they are. */
    var grandMaster = 1f
        set(value) {
            require(value.isFinite()) { "Grand master must be a finite number but was $value" }
            field = value.coerceIn(0f, 1f)
        }

    /** Takes all light away without touching any value, so releasing it restores the look. */
    var blackout = false

    /** Scales single fixtures or cells on top of the grand master, 0.0..1.0. Missing ones count as one. */
    var levels: Map<FixtureRef, Float> = emptyMap()

    /** Shown at full light, past their own dimmer and [levels]. Grand master and blackout still apply. */
    var flashed: Set<FixtureRef> = emptySet()

    /** Shown bright and white to find them on stage, without touching any value. */
    var highlighted: Set<FixtureRef> = emptySet()

    private val masterFactor: Float get() = if (blackout) 0f else grandMaster
    private val activeValues = mutableMapOf<TargetKey, MutableMap<Int, SourceEntry>>()


    /** Loads the show and clears all values that were previously set. */
    fun load() {
        activeValues.clear()
        updateCounter = 0L
        ShowBuilder().load(show)

    }




    /** Continues with an edited show. Values stay where the target still exists; an invalid show changes nothing. */
    fun replaceShow(changed: Showfile) {
        validateShow(changed)
        show = changed
        typesById = changed.fixtureTypesList.associateBy { it.id }
        patchesById = changed.patchList.associateBy { it.id }
        patchesByUniverse = byUniverse(changed)
        activeValues.keys.removeIf { !hasTarget(it.patchId, it.attribute, it.cell) }
    }

    private fun byUniverse(show: Showfile) = show.patchList.filter { it.address in 1..512 }.groupBy { it.universe }

    fun patch(patchId: Int): PatchEntry? = patchesById[patchId]

    /**
     * Sets a source value, clamped to the normalized range 0.0..1.0.
     * Throws IllegalArgumentException when the patch, cell, or channel attribute is invalid or the value is not finite.
     * With [keepOrder], a source that already holds the target only changes its value and does not become the latest
     * one again. A running fade uses this: whoever touches the target during the fade keeps it (LTP).
     * With [override], the value counts before all sources without it, even when it is lower (programmer).
     * Virtual-dimmer intensity is allowed even when the fixture has no physical dimmer channel.
     */
    fun setValue(
        source: Int, patchId: Int, attribute: Attribute, value: Float, cell: Int = 0, keepOrder: Boolean = false,
        override: Boolean = false,
    ) {
        // NaN passes coerceIn unchanged and would then win every HTP comparison.
        require(value.isFinite()) { "Value for patch $patchId must be a finite number but was $value" }
        val clampedValue = value.coerceIn(0.0f..1.0f)

        val patch = patchesById[patchId]
            ?: throw IllegalArgumentException("Patch $patchId does not exist")

        val fixture = typesById[patch.fixtureTypeId]
            ?: throw IllegalArgumentException("Fixture type ${patch.fixtureTypeId} of patch $patchId does not exist")

        val target = if (cell == 0){
            fixture.channelsList
        }
        else {
            val subFixture = fixture.subFixturesList.find { it.index == cell }
                ?: throw IllegalArgumentException("Cell $cell does not exist in Patch $patchId.")
            subFixture.channelsList
        }

        val hasAttribute = target.any { it.attribute == attribute }

        val isVirtualDimmer = (cell == 0 && attribute == Attribute.ATTRIBUTE_INTENSITY && patch.virtualDimmer)

        require(hasAttribute || isVirtualDimmer) {
            "Patch $patchId hat in Zelle $cell keinen Kanal für Attribut $attribute."
        }

        val key = TargetKey(patchId, cell, attribute)
        val sourcesForTarget = activeValues.getOrPut(key) { mutableMapOf() }
        sourcesForTarget[source] = SourceEntry(
            value = clampedValue,
            order = sourcesForTarget[source]?.order?.takeIf { keepOrder } ?: ++updateCounter,
            override = override,
        )
    }

    /** True when [setValue] would accept this target. */
    fun hasTarget(patchId: Int, attribute: Attribute, cell: Int = 0): Boolean = channelOf(patchId, attribute, cell) != null ||
            (cell == 0 && attribute == Attribute.ATTRIBUTE_INTENSITY && patchesById[patchId]?.virtualDimmer == true)

    /**
     * The value all sources add up to, before masters and inversion; null when no source holds the target.
     * [without] leaves one source out, which tells what comes up when it lets go.
     */
    fun value(patchId: Int, attribute: Attribute, cell: Int = 0, without: Int? = null): Float? {
        val channel = channelOf(patchId, attribute, cell)
        val precedence = if (channel == null) Precedence.PRECEDENCE_HTP else precedenceOf(channel)
        return resolveValue(patchId, cell, attribute, precedence, without)
    }

    /** Where a target rests when no source holds it: the default of its channel, or zero for a virtual dimmer. */
    fun defaultValue(patchId: Int, attribute: Attribute, cell: Int = 0): Float {
        val channel = channelOf(patchId, attribute, cell) ?: return 0f
        return (channel.defaultValue.toFloat() / if (channel.fineOffset > 0) 65535 else 255).coerceIn(0f, 1f)
    }

    private fun channelOf(patchId: Int, attribute: Attribute, cell: Int): ChannelDef? {
        val type = typesById[patchesById[patchId]?.fixtureTypeId] ?: return null
        val channels = if (cell == 0) type.channelsList else type.subFixturesList.find { it.index == cell }?.channelsList
        return channels?.firstOrNull { it.attribute == attribute }
    }

    /** Removes a source value; clearing a value that was never set is harmless. */
    fun clearValue(source: Int, patchId: Int, attribute: Attribute, cell: Int = 0) {
        val key = TargetKey(patchId, cell, attribute)
        val sourcesForTarget = activeValues[key] ?: return

        sourcesForTarget.remove(source)

        if (sourcesForTarget.isEmpty()) {
            activeValues.remove(key)
        }
    }

    /**
     * Builds a 512-byte frame for one universe; index 0 represents DMX address 1.
     * Universes without patches produce an all-zero frame.
     */
    fun frame(universe: Int): ByteArray {
        val dmxFrame = ByteArray(512)

        for (patch in patchesByUniverse[universe].orEmpty()) {
            val fixtureType = typesById[patch.fixtureTypeId] ?: continue

            // Resolve the virtual-dimmer factor: 1.0 when inactive, or 0.0 when active without a value.
            val whole = FixtureRef(patch.id)
            // A lit cell needs the dimmer it shares with the others.
            val cells = fixtureType.subFixturesList.map { FixtureRef(patch.id, it.index) }
            val lit = whole in highlighted || cells.any { it in highlighted }
            val full = lit || whole in flashed || cells.any { it in flashed }
            val vDimmerFactor = when {
                !patch.virtualDimmer || full -> 1f
                else -> resolveValue(patch.id, 0, Attribute.ATTRIBUTE_INTENSITY, Precedence.PRECEDENCE_HTP) ?: 0f
            }
            val sharedFactor = if (full) masterFactor else masterFactor * (levels[whole] ?: 1f)

            // Fixtures without a dimmer are darkened through their colors, the others through the dimmer alone.
            val sharedDimmer = fixtureType.channelsList.any { it.attribute == Attribute.ATTRIBUTE_INTENSITY }

            // 1. Process channels shared by the fixture (cell = 0).
            for (channel in fixtureType.channelsList) {
                writeChannelToFrame(
                    dmxFrame, patch, channel, cell = 0,
                    dimmerFactor = sharedFactor,
                    colorFactor = vDimmerFactor * if (sharedDimmer) 1f else sharedFactor,
                    lit = lit, full = full,
                )
            }

            // 2. Process channels belonging to each cell (cell = subFixture.index).
            for (subFixture in fixtureType.subFixturesList) {
                val ownDimmer = subFixture.channelsList.any { it.attribute == Attribute.ATTRIBUTE_INTENSITY }
                val cell = FixtureRef(patch.id, subFixture.index)
                val cellLit = whole in highlighted || cell in highlighted
                val cellFull = cellLit || whole in flashed || cell in flashed
                // The master works once: through the shared dimmer, else the dimmer of the cell, else its colors.
                val factor = (if (sharedDimmer) 1f else sharedFactor) * if (cellFull) 1f else levels[cell] ?: 1f
                for (channel in subFixture.channelsList) {
                    writeChannelToFrame(
                        dmxFrame, patch, channel, cell = subFixture.index,
                        dimmerFactor = factor,
                        colorFactor = vDimmerFactor * if (ownDimmer) 1f else factor,
                        lit = cellLit, full = cellFull,
                    )
                }
            }
        }

        return dmxFrame


        }

    private fun writeChannelToFrame(
        dmxFrame: ByteArray,
        patch: PatchEntry,
        channel: ChannelDef,
        cell: Int,
        dimmerFactor: Float,
        colorFactor: Float,
        lit: Boolean,
        full: Boolean,
    ) {
        // 1. Select precedence.
        val effectivePrecedence = precedenceOf(channel)

        // 2. Resolve the active normalized value from all sources.
        val activeFloat = resolveValue(patch.id, cell, channel.attribute, effectivePrecedence)

        val is16Bit = channel.fineOffset > 0
        val maxRawValue = if (is16Bit) 65535 else 255

        // 3. Without an active value the channel rests at its default from the fixture type.
        var level = activeFloat ?: (channel.defaultValue.coerceIn(0, maxRawValue).toFloat() / maxRawValue)

        if (full && channel.attribute == Attribute.ATTRIBUTE_INTENSITY) level = 1f
        if (lit) highlightOf(channel)?.let { level = it.coerceIn(0, maxRawValue).toFloat() / maxRawValue }

        // 4. Apply the masters: directly on dimmers, through the colors where there is no dimmer.
        when (channel.attribute) {
            Attribute.ATTRIBUTE_INTENSITY -> level *= dimmerFactor
            in ADDITIVE_COLORS -> level *= colorFactor
            // Cyan, magenta, and yellow take light away: dark means all of them fully in.
            in SUBTRACTIVE_COLORS -> level = 1f - (1f - level) * colorFactor
            else -> Unit
        }

        // 5. Mirror the movement for fixtures that hang the other way round.
        if (isInverted(patch, cell, channel.attribute)) level = 1f - level

        val rawValue = Math.round(level * maxRawValue).coerceIn(0, maxRawValue)

        // 6. Write bytes into the 512-byte frame; DMX addresses and channel offsets are one-based.
        val coarseIndex = (patch.address - 1) + (channel.offset - 1)
        if (coarseIndex in 0..511) {
            if (is16Bit) {
                dmxFrame[coarseIndex] = ((rawValue shr 8) and 0xFF).toByte()
                val fineIndex = (patch.address - 1) + (channel.fineOffset - 1)
                if (fineIndex in 0..511) {
                    dmxFrame[fineIndex] = (rawValue and 0xFF).toByte()
                }
            } else {
                dmxFrame[coarseIndex] = (rawValue and 0xFF).toByte()
            }
        }
    }

    /** Raw value that makes a fixture easy to find; null leaves the channel alone. The profile knows best. */
    private fun highlightOf(channel: ChannelDef): Int? = when {
        channel.highlightValue > 0 -> channel.highlightValue
        channel.attribute in WHITE_LIGHT -> 65535
        channel.attribute in SUBTRACTIVE_COLORS -> 0
        else -> null
    }

    /** An entry for a cell replaces the settings of the patch for that cell. */
    private fun isInverted(patch: PatchEntry, cell: Int, attribute: Attribute): Boolean {
        val override = if (cell == 0) null else patch.subFixturesList.find { it.index == cell }
        return when (attribute) {
            Attribute.ATTRIBUTE_PAN -> override?.invertPan ?: patch.invertPan
            Attribute.ATTRIBUTE_TILT -> override?.invertTilt ?: patch.invertTilt
            else -> false
        }
    }

    /** Unspecified intensity uses HTP; other unspecified attributes use LTP. */
    private fun precedenceOf(channel: ChannelDef): Precedence = when (channel.precedence) {
        Precedence.PRECEDENCE_HTP -> Precedence.PRECEDENCE_HTP
        Precedence.PRECEDENCE_LTP -> Precedence.PRECEDENCE_LTP
        else -> if (channel.attribute == Attribute.ATTRIBUTE_INTENSITY) Precedence.PRECEDENCE_HTP else Precedence.PRECEDENCE_LTP
    }

    private fun resolveValue(
        patchId: Int,
        cell: Int,
        attribute: Attribute,
        precedence: Precedence,
        without: Int? = null,
    ): Float? {
        val sources = activeValues[TargetKey(patchId, cell, attribute)] ?: return null
        var best: SourceEntry? = null
        for ((source, entry) in sources) {
            if (source == without) continue
            val old = best
            val wins = when {
                old == null -> true
                entry.override != old.override -> entry.override
                entry.override || precedence != Precedence.PRECEDENCE_HTP -> entry.order > old.order
                else -> entry.value > old.value
            }
            if (wins) best = entry
        }
        return best?.value
    }

}

private val ADDITIVE_COLORS = setOf(
    Attribute.ATTRIBUTE_RED,
    Attribute.ATTRIBUTE_GREEN,
    Attribute.ATTRIBUTE_BLUE,
    Attribute.ATTRIBUTE_WHITE,
    Attribute.ATTRIBUTE_AMBER,
    Attribute.ATTRIBUTE_UV,
)

private val WHITE_LIGHT = setOf(
    Attribute.ATTRIBUTE_INTENSITY,
    Attribute.ATTRIBUTE_RED,
    Attribute.ATTRIBUTE_GREEN,
    Attribute.ATTRIBUTE_BLUE,
    Attribute.ATTRIBUTE_WHITE,
)

private val SUBTRACTIVE_COLORS = setOf(
    Attribute.ATTRIBUTE_CYAN,
    Attribute.ATTRIBUTE_MAGENTA,
    Attribute.ATTRIBUTE_YELLOW,
)

/** A whole fixture, or one of its cells. */
data class FixtureRef(val patchId: Int, val cell: Int = 0)

private data class TargetKey(
    val patchId: Int,
    val cell: Int,
    val attribute: Attribute
)

private data class SourceEntry(
    val value: Float,
    val order: Long,
    val override: Boolean,
)


