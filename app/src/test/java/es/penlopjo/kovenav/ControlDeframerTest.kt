package es.penlopjo.kovenav

import es.penlopjo.kovenav.kove.ControlDeframer
import es.penlopjo.kovenav.kove.KoveProtocol
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The control-port deframer, the byte logic that parses **every** message the Kove TFT sends on
 * port 17818. It is split out of `KoveTcpServer.drainControl` into a pure unit so the shapes the
 * field log measured are pinned here, on the JVM, without the bike: the heartbeat the 2026 TFT
 * pings with (echoed byte for byte or the TFT refuses to open video), the framed JSON control
 * messages, the raw JSON objects, the garbage that must be resynced and the partial frames that
 * must wait for more bytes. The server keeps the loop and the side effects; this tests the bytes.
 */
class ControlDeframerTest {

    // ── helpers: the wire shapes, built without org.json (the framing is plain bytes) ──

    private fun heartbeat(): ByteArray = KoveProtocol.HEARTBEAT_PACKET.clone()

    /** `EE FD <len 4 bytes BE> <payload UTF-8> FF`, the framed control JSON shape. */
    private fun framed(payload: String, lenOverride: Int? = null): ByteArray {
        val body = payload.toByteArray(Charsets.UTF_8)
        val len = lenOverride ?: body.size
        val buf = ByteArray(2 + 4 + body.size + 1)
        buf[0] = KoveProtocol.FRAME_HEAD_HIGH
        buf[1] = KoveProtocol.FRAME_HEAD_LOW
        buf[2] = ((len shr 24) and 0xFF).toByte()
        buf[3] = ((len shr 16) and 0xFF).toByte()
        buf[4] = ((len shr 8) and 0xFF).toByte()
        buf[5] = (len and 0xFF).toByte()
        System.arraycopy(body, 0, buf, 6, body.size)
        buf[6 + body.size] = KoveProtocol.FRAME_TAIL
        return buf
    }

    private fun raw(json: String): ByteArray = json.toByteArray(Charsets.UTF_8)

    private fun jsonOf(step: ControlDeframer.Step): String =
        (step as ControlDeframer.Step.Parsed).events
            .filterIsInstance<ControlDeframer.Event.Json>().single().payload

    // ── 1. the heartbeat: the exact 6 bytes, echoed back ──

    @Test
    fun `el latido de 6 bytes se reconoce y se consumen los 6`() {
        val step = ControlDeframer.step(heartbeat())
        assertTrue(step is ControlDeframer.Step.Parsed)
        val parsed = step as ControlDeframer.Step.Parsed
        assertEquals(listOf(ControlDeframer.Event.Heartbeat), parsed.events)
        assertEquals(6, parsed.consumed)
        assertNull(parsed.note)
    }

    @Test
    fun `un latido con cola se consume solo el latido y la cola queda para el siguiente paso`() {
        // heartbeat + framed JSON glued: the first step consumes the 6 heartbeat bytes, the server
        // loops and the next step reads the frame.
        val buf = heartbeat() + framed("""{"msg_id":13}""")
        val first = ControlDeframer.step(buf) as ControlDeframer.Step.Parsed
        assertEquals(listOf(ControlDeframer.Event.Heartbeat), first.events)
        assertEquals(6, first.consumed)
        val second = ControlDeframer.step(buf.copyOfRange(6, buf.size)) as ControlDeframer.Step.Parsed
        assertEquals("""{"msg_id":13}""", jsonOf(second))
    }

    // ── 2. framed JSON ──

    @Test
    fun `un marco JSON completo se consume entero y su payload sale`() {
        val payload = """{"msg_id":27,"func":"TUC","act":"GET"}"""
        val buf = framed(payload)
        val step = ControlDeframer.step(buf) as ControlDeframer.Step.Parsed
        assertEquals(payload, jsonOf(step))
        assertEquals(buf.size, step.consumed)
        assertNull(step.note)
    }

    @Test
    fun `un marco con la cabecera de longitud incompleta espera mas bytes`() {
        // EE FD + only 2 of the 4 length bytes: not enough to read the length.
        val buf = byteArrayOf(KoveProtocol.FRAME_HEAD_HIGH, KoveProtocol.FRAME_HEAD_LOW, 0x00, 0x01)
        assertEquals(ControlDeframer.Step.NeedMore, ControlDeframer.step(buf))
    }

    @Test
    fun `un marco con la longitud leida pero el payload incompleto espera mas bytes`() {
        // EE FD <len=10> + only 4 payload bytes + FF would be 6 + 4 + 1 = 11 < frameLen 17.
        val buf = byteArrayOf(
            KoveProtocol.FRAME_HEAD_HIGH, KoveProtocol.FRAME_HEAD_LOW,
            0x00, 0x00, 0x00, 0x0A, // len = 10
            'a'.code.toByte(), 'b'.code.toByte(), 'c'.code.toByte(), 'd'.code.toByte(),
        )
        assertEquals(ControlDeframer.Step.NeedMore, ControlDeframer.step(buf))
    }

    @Test
    fun `una longitud de marco mayor de 65536 es basura y resincula saltando 2 bytes`() {
        val buf = framed("{}", lenOverride = 70000)
        val step = ControlDeframer.step(buf) as ControlDeframer.Step.Parsed
        assertTrue(step.events.isEmpty())
        assertEquals(2, step.consumed)
        assertEquals("bad control frame length 70000, resyncing", step.note)
    }

    @Test
    fun `una longitud negativa con bit alto es basura y resincula saltando 2 bytes`() {
        // len = 0xFFFFFFFF reads as -1 when taken as a signed Int.
        val buf = byteArrayOf(
            KoveProtocol.FRAME_HEAD_HIGH, KoveProtocol.FRAME_HEAD_LOW,
            0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(),
        )
        val step = ControlDeframer.step(buf) as ControlDeframer.Step.Parsed
        assertTrue(step.events.isEmpty())
        assertEquals(2, step.consumed)
        assertEquals("bad control frame length -1, resyncing", step.note)
    }

    // ── 3. raw JSON ──

    @Test
    fun `un objeto JSON crudo se consume hasta la llave de cierre`() {
        val payload = """{"msg_id":3,"name":"Ana","number":"555"}"""
        val buf = raw(payload)
        val step = ControlDeframer.step(buf) as ControlDeframer.Step.Parsed
        assertEquals(payload, jsonOf(step))
        assertEquals(buf.size, step.consumed)
    }

    @Test
    fun `las llaves anidadas se equilibran y el payload es el objeto entero`() {
        val payload = """{"a":{"b":{"c":1}},"d":[2,3]}"""
        val buf = raw(payload)
        val step = ControlDeframer.step(buf) as ControlDeframer.Step.Parsed
        assertEquals(payload, jsonOf(step))
        assertEquals(buf.size, step.consumed)
    }

    @Test
    fun `un objeto JSON crudo sin cerrar espera mas bytes`() {
        assertEquals(ControlDeframer.Step.NeedMore, ControlDeframer.step(raw("""{"msg_id":13""")))
    }

    @Test
    fun `dos objetos crudos pegados, el primer paso consume el primero`() {
        val buf = raw("""{"a":1}""") + raw("""{"b":2}""")
        val first = ControlDeframer.step(buf) as ControlDeframer.Step.Parsed
        assertEquals("""{"a":1}""", jsonOf(first))
        assertEquals(7, first.consumed)
        val second = ControlDeframer.step(buf.copyOfRange(7, buf.size)) as ControlDeframer.Step.Parsed
        assertEquals("""{"b":2}""", jsonOf(second))
    }

    // ── 4. garbage and resync ──

    @Test
    fun `una basura sin cabecera conocida alguna se descarta entera`() {
        val buf = byteArrayOf(0x7F, 0x7E, 0x7D, 0x7C) // no EE, no 0x02, no '{'
        assertEquals(ControlDeframer.Step.Discard, ControlDeframer.step(buf))
    }

    @Test
    fun `una basura con una cabecera conocida despues se salta hasta ella`() {
        // garbage byte then a framed JSON head: skip 1 byte to reach the EE.
        val buf = byteArrayOf(0x7F) + framed("""{"x":1}""")
        val step = ControlDeframer.step(buf) as ControlDeframer.Step.Parsed
        assertTrue(step.events.isEmpty())
        assertEquals(1, step.consumed)
        assertNull(step.note)
        // after the resync the frame reads on the next step
        val next = ControlDeframer.step(buf.copyOfRange(1, buf.size)) as ControlDeframer.Step.Parsed
        assertEquals("""{"x":1}""", jsonOf(next))
    }

    @Test
    fun `una basura con un latido despues se salta hasta el latido`() {
        val buf = byteArrayOf(0x7F, 0x7E) + heartbeat()
        val step = ControlDeframer.step(buf) as ControlDeframer.Step.Parsed
        assertTrue(step.events.isEmpty())
        assertEquals(2, step.consumed)
    }

    @Test
    fun `una basura con un objeto crudo despues se salta hasta la llave`() {
        val buf = byteArrayOf(0x7F) + raw("""{"y":2}""")
        val step = ControlDeframer.step(buf) as ControlDeframer.Step.Parsed
        assertTrue(step.events.isEmpty())
        assertEquals(1, step.consumed)
    }
}