package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.Json
import es.penlopjo.kovenav.core.JsonSmall
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val EPS = 1e-9

/**
 * The reader that turns a router reply into data. It is tested on the shapes the routers really
 * answer and on the shapes that must **not** be read: a truncated reply from the network, a second
 * document glued at the end, nesting deeper than the reader is allowed. On all of them the reader
 * answers `null`, and the router road is then not published: a half-read road painted on the Kove
 * is a road the rider follows.
 *
 * The reader answers a JSON **value**, so the guard the router decoder uses is `as? Json.Obj`
 * (the tested claim is that a scalar, an array and a broken document all fail that guard).
 */
class JsonSmallTest {

    private fun objOf(text: String) = JsonSmall.parse(text) as? Json.Obj

    @Test fun object_of_scalars() {
        val o = objOf("""{"code":"Ok","distance":1759,"duration":220,"flag":false,"n":null}""")!!
        assertEquals("Ok", o.s("code"))
        assertEquals(1759, o.i("distance"))
        assertEquals(220.0, o.d("duration"), EPS)
        assertEquals(false, (o.o("flag") as Json.Bool).v)
        assertTrue(o.o("n") is Json.Nul)
        assertEquals("", o.s("missing"))
        assertEquals(0, o.i("missing"))
        assertEquals(0.0, o.d("missing"), EPS)
        assertNull(o.o("missing"))
        assertEquals(emptyList<Json>(), o.a("missing"))
    }

    @Test fun nested_replies_are_read_by_path() {
        val o = objOf("""{"routes":[{"legs":[{"steps":[{"name":"Calle de X","maneuver":{"type":"turn"}}]}]}]}""")!!
        val r0 = o.a("routes")[0] as Json.Obj
        val legs = r0.a("legs")
        val s0 = (legs[0] as Json.Obj).a("steps")[0] as Json.Obj
        assertEquals("Calle de X", s0.s("name"))
        assertEquals("turn", (s0.o("maneuver") as Json.Obj).s("type"))
        assertEquals(1, legs.size)
        assertNull(r0.o("steps"))     // routes[0] has `legs`, not `steps`
        assertNull(o.at(2))           // {a,b}: index 2 is not a key
        assertNull((JsonSmall.parse("[1,2]") as Json.Arr).at(2))   // index 2 is not in [1,2]
    }

    @Test fun arrays_of_objects_and_of_numbers() {
        val o = objOf("""{"v":[[2.1714,41.3835],[2.1805,41.3901]],"k":[1,2,3],"s":["a","b"]}""")!!
        val v = o.a("v")
        assertEquals(2, v.size)
        assertEquals(2.1714 to 41.3835, (v[0] as Json.Arr).pair())
        assertEquals(listOf(1.0, 2.0, 3.0), (o.o("k") as Json.Arr).nums())
        assertEquals(listOf("a", "b"), (o.o("s") as Json.Arr).v.map { (it as Json.Str).v })
        // One number is not a pair: a reader that guesses a coordinate out of `[1]` invents a place.
        assertNull((Json.Arr(listOf(Json.Num(1.0))).pair()))
        assertNull((Json.Arr(listOf(Json.Str("x"), Json.Num(1.0))).pair()))
    }

    @Test fun strings_keep_what_the_road_names_need() {
        val o = objOf("""{"a":"Calle éscape","b":"línea\n","c":"ruta / tramo","d":"\"ab\""}""")!!
        assertEquals("Calle éscape", o.s("a"))
        assertEquals("línea\n", o.s("b"))
        assertEquals("ruta / tramo", o.s("c"))
        assertEquals("\"ab\"", o.s("d"))
        assertEquals("你好, 世界", objOf("""{"s":"你好, 世界"}""")!!.s("s"))
        // The `\u` escape is the ASCII way of the same name a router can send.
        assertEquals("Calle é", objOf("""{"s":"Calle \u00e9"}""")!!.s("s"))
        assertEquals("llave } y corchete [", objOf("""{"s":"llave } y corchete ["}""")!!.s("s"))
        assertEquals("C:\\tmp\\ruta", objOf("""{"p":"C:\\tmp\\ruta"}""")!!.s("p"))
        // The JSON `\t` escape is a tab char in the string, so the reader answers backslash-t
        // for the input `tab\there`: the assertion is the char the JSON really holds.
        assertEquals("tab\\there", objOf("""{"s":"tab\\there"}""")!!.s("s"))
    }

    @Test fun numbers_are_read_as_the_json_says() {
        val o = objOf("""{"a":-1590,"b":1.5e2,"c":0.0001,"d":9223372036854775807,"e":12,"f":-3.5}""")!!
        assertEquals(-1590, o.i("a"))
        assertEquals(150.0, o.d("b"), EPS)
        assertEquals(0.0001, o.d("c"), EPS)
        assertEquals(9.223372036854775807E18, o.d("d"), 2e6)
        assertEquals(12.0, o.d("e"), EPS)
        assertEquals(-3.5, o.d("f"), EPS)
    }

    @Test fun whitespace_and_empty_containers_are_legal() {
        val o = objOf(" \n { \"a\" : [ ] , \"b\" : { } } \t ")!!
        assertEquals(2, o.v.size)
        assertEquals(0, o.a("a").size)
        assertEquals(0, (o.o("b") as Json.Obj).v.size)
        assertEquals("", o.s("c"))
    }

    @Test fun a_second_document_at_the_end_is_not_read() {
        // A glued pair: the first document is read, and the rest must be only whitespace.
        assertNull(objOf("""{"a":1}{"b":2}"""))
        assertNull(objOf("""{"a":1} ]"""))
        assertNull(JsonSmall.parse("""[1,2] 3"""))
        assertEquals(listOf(1.0, 2.0), (JsonSmall.parse("""[1,2]""") as Json.Arr).nums())
    }

    @Test fun a_truncated_reply_is_not_read() {
        // The reply of a socket that closed mid-document: half a router reply is not a road.
        assertNull(objOf("""{"routes":[{"distance":1759"""))
        assertNull(objOf("""{"a":1"""))
        assertNull(objOf("""{"a":[1,2"""))
        assertNull(objOf("{"))
        assertNull(objOf("""{"a":"x"""))            // unterminated string
        assertNull(objOf("""{"a"}"""))
        assertNull(objOf("{a:1}"))                  // a key must be a string
        assertNull(objOf("""{"a"1}"""))
        assertTrue(JsonSmall.parse("[1,2]") != null)
    }

    @Test fun a_value_that_is_not_an_object_is_not_a_route() {
        // The guard `OsmSteps.decode` uses: `as? Json.Obj`.
        assertNull(objOf("null"))
        assertNull(objOf("2.5"))
        assertNull(objOf("[1,2]"))
        assertEquals(2.5, (JsonSmall.parse("2.5") as Json.Num).v, EPS)
    }

    @Test fun nesting_deeper_than_the_allowed_depth_is_not_read() {
        val deep = "[".repeat(JsonSmall.MAX_DEPTH + 5) + "]".repeat(JsonSmall.MAX_DEPTH + 5)
        assertNull(JsonSmall.parse(deep))
        assertTrue(JsonSmall.parse("[[[[1]]]]") != null)
        // The depth is counted in nesting, not in length: the 3000-point corridor is one array.
        val wide = "[" + (1..3000).joinToString(",") + "]"
        assertTrue(wide.length > 12000)
        assertEquals(3000, (JsonSmall.parse(wide) as Json.Arr).nums().size)
    }

    @Test fun a_bad_number_is_a_null_value() {
        assertNull(objOf("""{"b":1e}"""))
        // Java's parseDouble reads "1." as 1.0: the reader does not forbid what Java accepts.
        assertEquals(1.0, objOf("""{"c":1.}""")!!.d("c"), EPS)
        val o = objOf("""{"d":1e400}""")!!
        assertTrue(o.d("d") == Double.POSITIVE_INFINITY)   // parseDouble says so, the reader does not invent
    }

    @Test fun a_control_char_in_a_string_is_not_read() {
        // A raw tab inside a string: JSON forbids it, and reading it would hide a broken reply.
        assertNull(objOf("""{"a":"x	y"}"""))
        assertNull(objOf("""{"a":"x
y"}"""))
    }

    @Test fun the_reply_of_the_fixture_is_read_whole() {
        val o = objOf(OsmFixtures.reply(OsmFixtures.ride))!!
        val r0 = o.a("routes")[0] as Json.Obj
        val steps = ((r0.a("legs")[0]) as Json.Obj).a("steps")
        assertEquals(4, steps.size)
        assertEquals("Calle de Alpha", (steps[0] as Json.Obj).s("name"))
        // `exit_count` lives inside `maneuver`, which is the shape OSRM answers and the shape
        // `OsmSteps.decode` reads, so the assertion is on that path, not on the step level.
        assertEquals(2, ((steps[2] as Json.Obj).o("maneuver") as Json.Obj).i("exit_count"))
        assertEquals("roundabout", ((steps[2] as Json.Obj).o("maneuver") as Json.Obj).s("type"))
        assertEquals(listOf("A-2"), (steps[2] as Json.Obj).a("exit_names").map { (it as Json.Str).v })
        assertEquals("Aparcamientos de Gamma", (steps[2] as Json.Obj).s("name"))
        assertEquals(1761, r0.i("distance"))
        assertEquals(220, r0.i("duration"))
    }
}
