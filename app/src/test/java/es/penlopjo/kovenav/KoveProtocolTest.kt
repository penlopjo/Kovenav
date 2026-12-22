package es.penlopjo.kovenav

import es.penlopjo.kovenav.kove.KoveProtocol
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The pure halves of the Kove wire protocol that need no `org.json`: the 69-byte video size header
 * (the resolution the TFT is told before the H.264 stream) and the maneuver→Kove-icon table. The
 * icon numbering is a KoveMirror guess tuned against the bike (the field log prints
 * `maneuver=N → icono Kove M`), so the table is pinned here: an accidental edit to a family is a
 * wrong arrow on the dash, and the rider follows that arrow.
 */
class KoveProtocolTest {

    @Test
    fun `la cabecera de video mide 69 bytes y lleva ancho y alto en big endian`() {
        val h = KoveProtocol.videoSizeHeader(600, 1024)
        assertEquals(69, h.size)
        // the name "android" starts the header
        assertEquals('a'.code.toByte(), h[0])
        // width 600 = 0x0258, big endian at 65..66
        assertEquals(0x02.toByte(), h[65])
        assertEquals(0x58.toByte(), h[66])
        // height 1024 = 0x0400, big endian at 67..68
        assertEquals(0x04.toByte(), h[67])
        assertEquals(0x00.toByte(), h[68])
    }

    @Test
    fun `el nombre de la cabecera se trunca a 65 bytes`() {
        val h = KoveProtocol.videoSizeHeader(600, 1024, "X".repeat(100))
        assertEquals(69, h.size)
        for (i in 0 until 65) assertEquals('X'.code.toByte(), h[i])
        // the resolution still follows the truncated name
        assertEquals(0x02.toByte(), h[65])
    }

    @Test
    fun `la tabla de iconos mapea las familias de maniobra del SDK de Google`() {
        // straight / depart / nothing to draw
        assertEquals(0, KoveProtocol.koveIcon(0))
        assertEquals(0, KoveProtocol.koveIcon(1))
        // destination (left/right/straight)
        assertEquals(11, KoveProtocol.koveIcon(2))
        assertEquals(11, KoveProtocol.koveIcon(4))
        // hard left family / hard right family
        assertEquals(1, KoveProtocol.koveIcon(6))
        assertEquals(2, KoveProtocol.koveIcon(7))
        // slight left / slight right
        assertEquals(3, KoveProtocol.koveIcon(10))
        assertEquals(4, KoveProtocol.koveIcon(11))
        // u-turns
        assertEquals(7, KoveProtocol.koveIcon(14))
        // roundabouts: the whole 43..62 range
        assertEquals(8, KoveProtocol.koveIcon(43))
        assertEquals(8, KoveProtocol.koveIcon(62))
        // outside the table falls back to "nothing to draw"
        assertEquals(0, KoveProtocol.koveIcon(66))
        assertEquals(0, KoveProtocol.koveIcon(999))
    }
}