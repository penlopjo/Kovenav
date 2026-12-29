package es.penlopjo.kovenav.core

import org.w3c.dom.Element
import org.w3c.dom.Node
import java.util.Base64
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Lote 1 de T4.2: el parser puro del roadbook OpenRally 1.0.3 sobre GPX 1.1.
 *
 * La especificación oficial (XSD) y el ejemplo de prueba son de OpenRally.org bajo
 * CC BY 4.0 (github.com/openrally/openrally, `cross-country/`); quedaron capturados
 * el 2026-12-29 en `tmp/sweeps/2026-12-29-roadbook/` y el ejemplo vive byte a byte en
 * `app/src/test/resources/openrally-example.gpx` para el test JVM.
 *
 * DOM puro (`javax.xml`), no `XmlPullParser`: el lector de [GpxKml] necesita Android y
 * el test JVM no lo tiene; `javax.xml` está en las dos partes y no añade dependencia.
 *
 * Las filas **conservan el orden del fichero**: el ejemplo oficial repite distancias
 * (0,5 antes que 0,51 y 0,35 después de 0,6) porque la tira se lee en orden, no por
 * distancia; por eso no se ordena aquí nada.
 */
object OpenRally {
    const val NS = "http://www.openrally.org/xmlschemas/GpxExtensions/v1.0.3"

    /** Una marca dentro de una fila: [tag] es el nombre local (`wps`, `dz`, `stop`…). */
    data class Marker(
        val tag: String,
        val name: String? = null,
        val open: Int? = null,
        val clear: Int? = null,
        val allowed: Int? = null,
        val value: Double? = null,
    )

    data class Row(
        val distance: Double,
        val lat: Double,
        val lon: Double,
        val name: String? = null,
        val markers: List<Marker> = emptyList(),
        val tulip: String? = null,
        val notes: String? = null,
        val showCoordinates: Boolean = false,
    )

    data class Book(
        val units: String? = null,
        val total: Double? = null,
        val rows: List<Row> = emptyList(),
    )

    /** Qué es el contenido de un tulip o de una nota: texto, PNG o SVG. */
    enum class Drawing { TEXT, PNG, SVG }

    private val MARKERS = setOf(
        "dz", "fz", "speed", "wps", "wpc", "wpe", "wpm", "wpn", "wpp", "wpv",
        "danger", "onedanger", "twodanger", "threedanger", "stop", "neutralization",
        "checkpoint", "timecontrol", "cap", "fuel", "endfuel", "fn", "ft",
        "dss", "ass", "startspecialstage", "finishspecialstage", "startofassistance",
        "finishofassistance", "startofzone", "endofzone", "endtireservice",
        "begintireservice", "fire", "helicopter", "medical", "police", "radio",
        "spectators", "toilets", "village", "sensitivezone", "passagecontrol",
        "stopcontrol", "giveway", "reset", "dt",
    )

    /** Parsea un GPX con extensiones `openrally:`; lanza si no es XML o no lleva filas. */
    fun parse(text: String): Book {
        val factory = DocumentBuilderFactory.newInstance()
        factory.isNamespaceAware = true
        factory.isExpandEntityReferences = false
        try {
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
        } catch (_: Throwable) {
            // No todos los parsers conocen el feature; con las entidades expandidas fuera
            // el riesgo de XXE ya queda abajo.
        }
        val doc = try {
            factory.newDocumentBuilder()
                .parse(org.xml.sax.InputSource(java.io.StringReader(text)))
        } catch (e: Exception) {
            throw IllegalArgumentException("el roadbook no es un XML valido: ${e.message}", e)
        }
        val root = doc.documentElement
        if (root.localName != "gpx") throw IllegalArgumentException("no es un GPX: <${root.nodeName}>")
        var units: String? = null
        var total: Double? = null
        val rows = mutableListOf<Row>()
        walk(root) { el ->
            when (el.localName) {
                "wpt" -> rowOf(el)?.let { rows += it }
                "metadata" -> {
                    units = orMeta(el, "units") ?: units
                    total = orMeta(el, "distance")?.toDoubleOrNull() ?: total
                }
            }
        }
        if (rows.isEmpty()) throw IllegalArgumentException("el GPX no lleva filas openrally:distance")
        return Book(units, total, rows)
    }

    /** Baja por el DOM sin entrar en filas ni en metadata: el `distance` de una fila no
     *  puede leerse como metadata y un wpt anidado en un rte sí debe encontrarse. */
    private fun walk(node: Node, visit: (Element) -> Unit) {
        val kids = node.childNodes
        for (i in 0 until kids.length) {
            val c = kids.item(i)
            if (c !is Element) continue
            if (c.localName == "wpt" || c.localName == "metadata") visit(c) else {
                visit(c)
                walk(c, visit)
            }
        }
    }

    private fun rowOf(wpt: Element): Row? {
        val ext = children(wpt).firstOrNull { it.localName == "extensions" } ?: return null
        val tags = children(ext).filter { it.namespaceURI == NS }
        val distance = tags.firstOrNull { it.localName == "distance" }
            ?.textContent?.trim()?.toDoubleOrNull() ?: return null
        val markers = tags.filter { it.localName in MARKERS }.map { m ->
            Marker(
                tag = m.localName,
                name = m.getAttribute("name").ifBlank { null },
                open = m.getAttribute("open").toIntOrNull(),
                clear = m.getAttribute("clear").toIntOrNull(),
                allowed = m.getAttribute("allowed").toIntOrNull(),
                value = m.textContent.trim().toDoubleOrNull(),
            )
        }
        return Row(
            distance = distance,
            lat = wpt.getAttribute("lat").toDoubleOrNull() ?: 0.0,
            lon = wpt.getAttribute("lon").toDoubleOrNull() ?: 0.0,
            name = children(wpt).firstOrNull { it.localName == "name" }
                ?.textContent?.trim()?.ifEmpty { null },
            markers = markers,
            tulip = tags.firstOrNull { it.localName == "tulip" }
                ?.textContent?.trim()?.ifEmpty { null },
            notes = tags.firstOrNull { it.localName == "notes" }
                ?.textContent?.trim()?.ifEmpty { null },
            showCoordinates = tags.any { it.localName == "show_coordinates" },
        )
    }

    private fun orMeta(meta: Element, tag: String): String? =
        children(meta).flatMap { children(it) }
            .firstOrNull { it.namespaceURI == NS && it.localName == tag }
            ?.textContent?.trim()?.ifEmpty { null }

    private fun children(el: Element): List<Element> {
        val out = mutableListOf<Element>()
        val kids = el.childNodes
        for (i in 0 until kids.length) {
            val c = kids.item(i)
            if (c is Element) out += c
        }
        return out
    }

    /** Distancias parciales entre filas consecutivas, **en orden de fichero** (la tira se
     *  lee en orden; el ejemplo oficial repite 0,5 y 0,51 y hay parciales negativos). */
    fun partials(rows: List<Row>): List<Double> = rows.zipWithNext { a, b -> b.distance - a.distance }

    /** Qué es el contenido de un tulip o una nota: texto, PNG (base64 crudo o data URI)
     *  o SVG. null cuando la fila no lleva dibujo. */
    fun drawingKind(raw: String?): Drawing? = when {
        raw == null -> null
        raw.trimStart().startsWith("<svg") -> Drawing.SVG
        raw.startsWith("data:image/svg") -> Drawing.SVG
        raw.startsWith("data:image/png;base64,") -> Drawing.PNG
        else -> pngMagic(raw)
    }

    private fun pngMagic(raw: String): Drawing {
        val body = raw.substringAfter(',', raw).trim()
        return try {
            val bytes = Base64.getMimeDecoder().decode(body)
            if (bytes.size >= 8 && bytes[0] == 0x89.toByte() && bytes[1] == 'P'.code.toByte()) {
                Drawing.PNG
            } else {
                Drawing.TEXT
            }
        } catch (_: IllegalArgumentException) {
            Drawing.TEXT
        }
    }

    /** **El tulipán como bytes** (lote 4 de T4.2): el export Rally Navigator 2 / TerraPirata
     *  (y el ejemplo oficial, en `openrally:tulip`) lleva el dibujo como
     *  `data:image/png;base64,…`. Lo decodifica a bytes y valida la magia PNG; lo que no sea un
     *  PNG decodable (SVG, texto, vacío) sale `null` y la hoja cae a la etiqueta de la fila.
     *  Pura para que el test JVM la pruebe (`java.util.Base64`, minSdk 31). */
    fun pngBytes(text: String?): ByteArray? {
        val raw = text?.trim()?.takeIf { it.startsWith("data:image/png;base64,") } ?: return null
        val bytes = try {
            Base64.getMimeDecoder().decode(raw.substringAfter(','))
        } catch (_: IllegalArgumentException) {
            return null
        }
        if (bytes.size < 8 || bytes[0] != 0x89.toByte() || bytes[1] != 'P'.code.toByte()) return null
        return bytes
    }

    /** El dibujo de la fila: el tulipán si es un PNG decodable, si no las notas si ésas lo son
     *  (TerraPirata lleva el mismo dibujo en las dos casillas), si no `null`. */
    fun tulipPng(row: Row): ByteArray? = pngBytes(row.tulip) ?: pngBytes(row.notes)
}