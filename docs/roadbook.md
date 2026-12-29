# Roadbook (T4.2)

**Estado:** lote 1 hecho (parser puro + test JVM contra el ejemplo oficial). Lote 2 (panel de
solo lectura en móvil y TFT) y lote 3 (generar desde ruta/track) pendientes. El roadbook PDF del
rider (`rodibook-roadbook-2021-pro.pdf`, 2026-12-29) es **referencia visual y sólo-lectura**:
es una imagen raster 468×29998 px sin capa de texto, como el PDF escaneado de DMD2 (que se muestra
y se desplaza a mano; la navegación por filas es sólo de OpenRally).

## Qué es un roadbook OpenRally

Un GPX 1.1 con extensiones en el namespace `http://www.openrally.org/xmlschemas/GpxExtensions/v1.0.3`
(XSD oficial v1.0.3). Cada `<wpt>` lleva `<openrally:distance>` (obligatorio) y marcas: zonas de
velocidad (`dz` con contenido o `speed` suelto, `fz` cierra), peligros (`danger`, `wps` con `open`/
`clear` en metros según FIM), paradas (`stop` en segundos, `neutralization`), controles (`cap`,
`timecontrol` con `allowed` en minutos al siguiente, `checkpoint`), repostaje (`fuel`, `endfuel`,
`fn`/`ft`), servicios (`toilets`, `medical`, `fuel`…), dibujos (`tulip` y `notes` como texto,
PNG base64 o SVG, v1.0.0) y `show_coordinates`. Metadatos: `units` (metric/statute) y `distance`
total.

**Especificación y ejemplo**: OpenRally.org, **CC BY 4.0**, `github.com/openrally/openrally`
(`cross-country/openrally.xsd` y `cross-country/example.gpx`). Capturados el 2026-12-29 en
`tmp/sweeps/2026-12-29-roadbook/`; el ejemplo vive byte a byte en
`app/src/test/resources/openrally-example.gpx` (fixture del test JVM). **No inventar formato**:
la regla del `Todo.md` exigía especificación oficial y ejemplos con licencia antes de programar.

## Reglas del parser (`core/OpenRally.kt`)

- **El orden del fichero manda**: la tira se lee en orden, no por distancia. El ejemplo oficial
  repite distancias (0,5 antes que 0,51; 0,35 después de 0,6) y hay parciales negativos; `partials`
  es la diferencia entre filas consecutivas **en orden de fichero**.
- **DOM puro** (`javax.xml.parsers`), no `XmlPullParser`: el lector de `GpxKml` necesita Android y
  el test JVM no lo tiene; `javax.xml` existe en las dos partes y no añade dependencia. Entidades
  expandidas fuera y `disallow-doctype-decl` cuando el parser lo conozca.
- Un GPX sin ninguna fila con `openrally:distance` se **rechaza** (`IllegalArgumentException`):
  un track normal de GPX no es un roadbook.
- `drawingKind` clasifica tulip/notas en `TEXT` / `PNG` (base64 crudo o data URI, con magia
  `89 50 4E 47`) / `SVG`.

## Lotes siguientes

- **Lote 2**: panel de solo lectura (móvil + TFT) con el tema oscuro del PDF del rider como
  referencia; avance por posición + corrección manual; una línea de log por puerta (norma dura 5);
  superficie de lectura **sin clave de anillo** (norma dura 2).
- **Lote 3** (opcional): generar el roadbook desde la ruta/track cargada, como DMD2 (rumbo por
  bearing puro entre puntos; rotondas con la salida a su ángulo real).

## Comprobaciones

`OpenRallyTest` (6 tests): lectura completa del ejemplo oficial (21 filas, unidades y total),
marcas con atributos y valores, clasificación de tulips/notas, parciales con negativos, y rechazo
de un GPX sin filas openrally. Suite completa, `size-check`, `ring-keys`, lint baseline y
`root-sweep` verdes en el commit del lote 1.