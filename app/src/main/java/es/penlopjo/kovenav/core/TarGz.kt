package es.penlopjo.kovenav.core

import java.io.ByteArrayInputStream
import java.util.zip.GZIPInputStream

/**
 * El `.tar.gz` que AEMET publica (Todo Fase D, D2): descomprimir gzip y leer el TAR, **puro**,
 * para que la prueba JVM camine el mismo código que la app. Java trae gzip de calle
 * ([GZIPInputStream]) pero no lector de TAR, así que el formato se lee a mano: cabeceras de
 * 512 bytes (nombre, tamaño en octal, typeflag), datos rellenados a 512 y un bloque de ceros al
 * final. Sólo salen los ficheros regulares: los directorios, los enlaces y los nombres largos de
 * GNU se saltan (sus datos se omiten igual, y los nombres de AEMET son ASCII cortos).
 */
object TarGz {

    fun gunzip(data: ByteArray): ByteArray =
        GZIPInputStream(ByteArrayInputStream(data)).use { it.readBytes() }

    /** Bytes del TAR → ficheros por nombre. Una cabecera que no sea fichero regular no produce
     *  entrada, pero su cuerpo se omite igual (el avance al siguiente bloque es el mismo). */
    fun files(data: ByteArray): Map<String, ByteArray> {
        val out = LinkedHashMap<String, ByteArray>()
        var i = 0
        while (i + 512 <= data.size) {
            val header = data.copyOfRange(i, i + 512)
            if (header.all { it == 0.toByte() }) break // marca de fin de archivo
            val name = cStr(header, 0, 100)
            val prefix = cStr(header, 345, 155)
            val size = octal(header, 124, 12)
            val type = header[156].toInt().toChar()
            val bodyStart = i + 512
            val bodyEnd = bodyStart + size
            if (size > 0 && bodyEnd <= data.size && (type == '0' || type == '\u0000')) {
                val full = if (prefix.isEmpty()) name else "$prefix/$name"
                out[full] = data.copyOfRange(bodyStart, bodyEnd)
            }
            i = bodyStart + (size + 511) / 512 * 512 // el cuerpo se rellena a 512
        }
        return out
    }

    private fun cStr(b: ByteArray, off: Int, len: Int): String {
        val end = (off until off + len).firstOrNull { b[it] == 0.toByte() } ?: off + len
        return String(b, off, end - off, Charsets.ISO_8859_1)
    }

    private fun octal(b: ByteArray, off: Int, len: Int): Int =
        String(b, off, len, Charsets.ISO_8859_1).trim { it <= ' ' }.toIntOrNull(8) ?: 0
}