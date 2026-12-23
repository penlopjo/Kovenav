package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.SosMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Locale

/**
 * Todo T2.2: el mensaje puro del SMS de SOS. El enlace de Maps (punto decimal),
 * el texto con la hora, la marca `PRUEBA` del modo prueba y el enmascarado de
 * teléfonos para el log.
 *
 * El test de la hora hace **round-trip** parse→format: parsea «14:35» en la zona
 * horaria de la máquina y comprueba que [SosMessage.sosText] devuelve esa misma
 * hora, así el test pasa en cualquier zona horaria (no compara contra un literal
 * de hora que dependería del UTC de la máquina).
 */
class SosMessageTest {

    @Test
    fun `the maps link uses a dot decimal separator`() {
        // Una URL exige punto decimal; con coma Google Maps no la interpreta.
        assertEquals(
            "https://maps.google.com/?q=40.416800,-3.703800",
            SosMessage.mapsLink(40.4168, -3.7038),
        )
    }

    @Test
    fun `the sos text carries the hour and the maps link`() {
        val hour = SimpleDateFormat("HH:mm", Locale.US)
        val timeMs = hour.parse("14:35")!!.time // round-trip en la zona horaria local
        val text = SosMessage.sosText(40.4168, -3.7038, timeMs)
        assertTrue(text.contains("14:35"))
        assertTrue(text.contains("https://maps.google.com/?q=40.416800,-3.703800"))
        assertTrue(!text.startsWith("PRUEBA"))
    }

    @Test
    fun `the test mode marks the message as PRUEBA`() {
        val hour = SimpleDateFormat("HH:mm", Locale.US)
        val timeMs = hour.parse("09:05")!!.time
        val text = SosMessage.sosText(40.0, -3.0, timeMs, test = true)
        assertTrue(text.startsWith("PRUEBA · "))
        assertTrue(text.contains("09:05"))
    }

    @Test
    fun `maskPhone hides all but the last three digits`() {
        assertEquals("*********678", SosMessage.maskPhone("+34612345678"))
        assertEquals("*234", SosMessage.maskPhone("1234"))
    }

    @Test
    fun `maskPhone of a short number is fully masked`() {
        assertEquals("***", SosMessage.maskPhone("12"))
        assertEquals("***", SosMessage.maskPhone("123"))
    }
}