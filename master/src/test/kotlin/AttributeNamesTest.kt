package archx.master.guilink

import dev.archx.schema.Attribute
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AttributeNamesTest {
    private val named = Attribute.values().filter {
        it != Attribute.ATTRIBUTE_UNSPECIFIED && it != Attribute.UNRECOGNIZED
    }

    @Test
    fun fixedNames() {
        assertEquals("Dimmer", AttributeNames.nameOf(Attribute.ATTRIBUTE_INTENSITY))
        assertEquals("Red", AttributeNames.nameOf(Attribute.ATTRIBUTE_RED))
        assertEquals("Green", AttributeNames.nameOf(Attribute.ATTRIBUTE_GREEN))
        assertEquals("Blue", AttributeNames.nameOf(Attribute.ATTRIBUTE_BLUE))
        assertEquals("White", AttributeNames.nameOf(Attribute.ATTRIBUTE_WHITE))
        assertEquals("Amber", AttributeNames.nameOf(Attribute.ATTRIBUTE_AMBER))
        assertEquals("UV", AttributeNames.nameOf(Attribute.ATTRIBUTE_UV))
        assertEquals("Pan", AttributeNames.nameOf(Attribute.ATTRIBUTE_PAN))
        assertEquals("Tilt", AttributeNames.nameOf(Attribute.ATTRIBUTE_TILT))
    }

    @Test
    fun otherNamesAreReadableFromTheEnumName() {
        assertEquals("Color Wheel", AttributeNames.nameOf(Attribute.ATTRIBUTE_COLOR_WHEEL))
        assertEquals("Pan Tilt Speed", AttributeNames.nameOf(Attribute.ATTRIBUTE_PAN_TILT_SPEED))
        assertEquals("Gobo", AttributeNames.nameOf(Attribute.ATTRIBUTE_GOBO))
    }

    @Test
    fun unspecifiedAndUnrecognizedHaveNoName() {
        assertNull(AttributeNames.nameOf(Attribute.ATTRIBUTE_UNSPECIFIED))
        assertNull(AttributeNames.nameOf(Attribute.UNRECOGNIZED))
    }

    @Test
    fun everyAttributeHasANameAndNamesAreUnique() {
        val names = named.map { assertNotNull(AttributeNames.nameOf(it), "kein Name für $it") }
        assertEquals(names.size, names.toSet().size, "Namen nicht eindeutig: $names")
        assertTrue(names.all { it.isNotBlank() && it.all { c -> c.code < 128 } }, "nur ASCII, nicht leer")
    }

    @Test
    fun fromNameIsTheExactInverse() {
        for (a in named) assertEquals(a, AttributeNames.attributeFromName(AttributeNames.nameOf(a)!!), "Attribut $a")
    }

    @Test
    fun unknownOrDifferentlyCasedNamesAreNull() {
        assertNull(AttributeNames.attributeFromName("Foo"))
        assertNull(AttributeNames.attributeFromName(""))
        assertNull(AttributeNames.attributeFromName("rot"))     // Groß-/Kleinschreibung zählt
        assertNull(AttributeNames.attributeFromName("ATTRIBUTE_RED"))
    }
}
