package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.TarGz
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPOutputStream

/**
 * El lector del `.tar.gz` de AEMET (Todo Fase D, D2) en código **puro**: gzip de ida y vuelta,
 * ficheros regulares sí y directorios no, prefijo ustar, cuerpos que no son múltiplo de 512 y
 * basura que no inventa ficheros ni bucla. El TAR se construye a mano en el test (cabecera de
 * 512 bytes: nombre, tamaño en octal a 124, typeflag a 156, magic `ustar` a 257), que es la
 * misma estructura que lee [TarGz.files].
 */
class TarGzTest {

    private fun header(name: String, size: Int, type: Char = '0', prefix: String = ""): ByteArray {
        val h = ByteArray(512)
        name.toByteArray(Charsets.ISO_8859_1).copyInto(h, 0)
        prefix.toByteArray(Charsets.ISO_8859_1).copyInto(h, 345)
        "%11o".format(size).toByteArray(Charsets.ISO_8859_1).copyInto(h, 124)
        h[156] = type.code.toByte()
        "ustar\u0000".toByteArray(Charsets.ISO_8859_1).copyInto(h, 257)
        return h
    }

    private fun body(text: String): ByteArray {
        val b = text.toByteArray(Charsets.ISO_8859_1)
        val pad = ByteArray((512 - b.size % 512) % 512)
        return b + pad
    }

    private fun gzip(data: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { it.write(data) }
        return out.toByteArray()
    }

    @Test
    fun gzipDeIdaYVuelta() {
        val hola = "hola aemet".toByteArray()
        assertArrayEquals(hola, TarGz.gunzip(gzip(hola)))
        assertArrayEquals(ByteArray(0), TarGz.gunzip(gzip(ByteArray(0))))
    }

    @Test
    fun losRegularesSiLosDirectoriosNo() {
        val tar = header("a.txt", 3) + body("AAA") +
            header("dir/", 0, '5') +
            header("b.txt", 2) + body("BB") +
            ByteArray(1024) // marca de fin
        val files = TarGz.files(tar)
        assertEquals(setOf("a.txt", "b.txt"), files.keys)
        assertEquals("AAA", String(files.getValue("a.txt")))
        assertEquals("BB", String(files.getValue("b.txt")))
    }

    @Test
    fun elPrefijoUstarSeAntepone() {
        val tar = header("aviso.geojson", 5, prefix = "tmp/av") + body("hello") + ByteArray(1024)
        val files = TarGz.files(tar)
        assertEquals(setOf("tmp/av/aviso.geojson"), files.keys)
        assertEquals("hello", String(files.getValue("tmp/av/aviso.geojson")))
    }

    @Test
    fun cuerposQueNoSonMultiploDe512() {
        val big = "x".repeat(600)
        val tar = header("grande.txt", 600) + body(big) +
            header("peque.txt", 1) + body("y") +
            ByteArray(1024)
        val files = TarGz.files(tar)
        assertEquals(2, files.size)
        assertEquals(big, String(files.getValue("grande.txt")))
        assertEquals("y", String(files.getValue("peque.txt")))
    }

    @Test
    fun laBasuraNoInventaNadaNiBucla() {
        assertTrue(TarGz.files(ByteArray(0)).isEmpty())
        assertTrue(TarGz.files(ByteArray(512)).isEmpty()) // una cabecera de ceros: fin al instante
        assertTrue(TarGz.files("<html>error</html>".toByteArray()).isEmpty())
        // Cabecera con tamaño grande pero sin cuerpo: se omite y el avance no bucla.
        val roto = header("roto.txt", 99999) + ByteArray(10)
        assertTrue(TarGz.files(roto).isEmpty())
    }
}