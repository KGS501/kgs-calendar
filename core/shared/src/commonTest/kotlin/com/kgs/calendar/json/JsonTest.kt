package com.kgs.calendar.json

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Expected values are Android org.json's output for the same calls. */
class JsonTest {
    @Test
    fun writesLikeAndroid() {
        val o = JSONObject().put("b", 1).put("a", "x/y\"z\n").put("d", 2.0).put("e", 2.5).put("n", JSONObject.NULL)
            .put("arr", JSONArray().put(1).put("s").put(JSONObject().put("k", true)))
        assertEquals("""{"b":1,"a":"x\/y\"z\n","d":2,"e":2.5,"n":null,"arr":[1,"s",{"k":true}]}""", o.toString())
        o.put("b", null)
        assertFalse(o.has("b"))
    }

    @Test
    fun readsLikeAndroid() {
        val o = JSONObject("""{"s":"t","i":"42","l":12345678901,"b":"TRUE","n":null,"o":{"x":[1,2]}}""")
        assertEquals(42, o.getInt("i"))
        assertEquals(12345678901L, o.getLong("l"))
        assertTrue(o.optBoolean("b"))
        assertEquals("null", o.optString("n"))
        assertEquals("fallback", o.optString("missing", "fallback"))
        assertTrue(o.isNull("n"))
        assertTrue(o.isNull("missing"))
        assertEquals(2, o.getJSONObject("o").getJSONArray("x").getInt(1))
        assertNull(o.optJSONObject("s"))
        assertEquals("""{"s":"t","i":"42","l":12345678901,"b":"TRUE","n":null,"o":{"x":[1,2]}}""", o.toString())
        assertEquals("é\u0001", JSONObject("""{"u":"é\u0001"}""").getString("u"))
    }

    @Test
    fun enforcesMaximumNestingDepth() {
        val validArray = "[".repeat(64) + "]".repeat(64)
        assertEquals(1, JSONArray(validArray).length())
        val tooDeepArray = "[".repeat(65) + "]".repeat(65)
        assertFailsWith<JSONException> { JSONArray(tooDeepArray) }

        val validObject = "{\"a\":".repeat(64) + "1" + "}".repeat(64)
        assertTrue(JSONObject(validObject).has("a"))
        val tooDeepObject = "{\"a\":".repeat(65) + "1" + "}".repeat(65)
        assertFailsWith<JSONException> { JSONObject(tooDeepObject) }
    }

    @Test
    fun rejectsMalformedUnicodeEscapesWithJsonException() {
        assertFailsWith<JSONException> { JSONObject("""{"u":"\uZZZZ"}""") }
        assertFailsWith<JSONException> { JSONObject("""{"u":"\u+041"}""") }
        assertFailsWith<JSONException> { JSONObject("""{"u":"\u-041"}""") }
    }
}
