package archx.master.guilink

import dev.archx.schema.Attribute

/**
 * Namen, unter denen die GUI die Attribute kennt (z. B. "Rot", "Dimmer"). Die GUI kennt das
 * Enum `Attribute` aus showfile.proto nicht (Modularität), nur diese Zeichenketten.
 *
 * Regeln (AttributeNamesTest):
 *  - Jedes Attribut außer UNSPECIFIED und UNRECOGNIZED hat genau einen Namen, alle Namen sind eindeutig.
 *  - [attributeFromName] ist die exakte Umkehrung (Groß-/Kleinschreibung zählt), unbekannt -> null.
 *  - Feste Namen: INTENSITY="Dimmer", RED="Rot", GREEN="Gruen", BLUE="Blau", WHITE="Weiss",
 *    AMBER="Amber", UV="UV", PAN="Pan", TILT="Tilt" (ASCII: keine Umlaute im Protokoll).
 *  - Alle anderen: ein lesbarer Name aus dem Enum-Namen, z. B. ATTRIBUTE_COLOR_WHEEL -> "Color Wheel".
 */
object AttributeNames {
    /** Name für die GUI; null für UNSPECIFIED/UNRECOGNIZED. */
    private val keyAttribute = mapOf<Attribute, String>(
        Attribute.ATTRIBUTE_INTENSITY to "Dimmer",

        Attribute.ATTRIBUTE_RED to "Red",
        Attribute.ATTRIBUTE_GREEN to "Green",

        Attribute.ATTRIBUTE_BLUE to "Blue",
        Attribute.ATTRIBUTE_WHITE to "White",

        Attribute.ATTRIBUTE_AMBER to "Amber",
        Attribute.ATTRIBUTE_UV to "UV",

        Attribute.ATTRIBUTE_PAN to "Pan",
        Attribute.ATTRIBUTE_TILT to "Tilt",
    )

    private val nameToAttribute: Map<String, Attribute> by lazy {
        Attribute.entries
            .mapNotNull { attribute -> nameOf(attribute)?.let { name -> name to attribute } }
            .toMap()
    }

    fun nameOf(attribute: Attribute): String? {
        // TODO: feste Tabelle für die neun Namen oben, sonst aus attribute.name ableiten:
        //       "ATTRIBUTE_" abschneiden, '_' -> ' ', jedes Wort groß am Anfang, Rest klein.

        if (attribute == Attribute.UNRECOGNIZED || attribute == Attribute.ATTRIBUTE_UNSPECIFIED) {
            return null
        }

        return keyAttribute[attribute]
            ?: formatEnumName(attribute.name)

    }

    /** Umkehrung von [nameOf]; null, wenn der Name unbekannt ist. */
    fun attributeFromName(name: String): Attribute? {
        // TODO: Map<String, Attribute> einmal aus Attribute.values() aufbauen (ohne UNSPECIFIED/UNRECOGNIZED).
        return nameToAttribute[name]
    }

    private fun formatEnumName(enumName: String): String {
        return enumName
            .removePrefix("ATTRIBUTE_")
            .split('_')
            .joinToString(" ") { word ->
                word.lowercase().replaceFirstChar { it.uppercaseChar() }
            }
    }
}
