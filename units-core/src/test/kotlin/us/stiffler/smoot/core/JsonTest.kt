package us.stiffler.smoot.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class JsonTest {
    @Test fun parsesNestedValuesInOrder() {
        val v = Json.parse("""{"b": [1, 2.5, "x\u0041\n"], "a": {"t": true, "f": false, "n": null}, "e": -1.5e-3}""") as Map<*, *>
        assertEquals(listOf("b", "a", "e"), v.keys.toList())
        val list = v["b"] as List<*>
        assertEquals("1", (list[0] as Json.Number).text)
        assertEquals("xA\n", list[2])
        assertEquals(mapOf("t" to true, "f" to false, "n" to null), v["a"])
        assertEquals("-1.5e-3", (v["e"] as Json.Number).text)
        assertFailsWith<Json.ParseException> { Json.parse("""{"a": 1""") }
        assertFailsWith<Json.ParseException> { Json.parse("""{"a": 1} x""") }
    }

    /** Expected values are what CPython 3 prints. */
    @Test fun printsNumbersAsPython() {
        assertEquals("2013.78", Json.pyStr(Json.Number("2013.780")))
        assertEquals("2000", Json.pyStr(Json.Number("2000")))
        assertEquals("2000.0", Json.pyStr(Json.Number("2000.0")))
        assertEquals("1e+16", Json.pyStr(Json.Number("1e16")))
        assertEquals("1.5e-05", Json.pyStr(Json.Number("0.000015")))
        assertEquals("0.0001", Json.pyStr(Json.Number("1e-4")))
        assertEquals("1234567890123456.0", Json.pyRepr(1234567890123456.0))
        assertEquals("0.1", Json.pyRepr(0.1))
        assertEquals("0.30000000000000004", Json.pyRepr(0.1 + 0.2))
        assertEquals("2024.0833333333333", Json.pyRepr(2024 + 1 / 12.0))
        assertEquals("1913.25", Json.pyRepr(1913 + 3 / 12.0))
        assertEquals("31.471122448979585", Json.pyRepr(308.417 / 9.8))
        assertEquals("-2.5", Json.pyRepr(-2.5))
        assertEquals("23.42", Json.pyStr("23.42"))
        assertTrue(Json.pyValidFloat(" 23.42 "))
        assertTrue(Json.pyValidFloat(Json.Number("5")))
        assertFalse(Json.pyValidFloat("n/a"))
        assertFalse(Json.pyValidFloat(null))
    }
}
