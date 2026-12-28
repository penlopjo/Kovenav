# Reparación de rutas GPX (Todo Fase D, D4)

Estado: **programado** (regla pura + cableado en la importación). Pendiente de campo: ver una
reparación en la carta con un fichero de editor (`[campo]`).

## El problema

Los ficheros que vienen de editores de GPX mezclan elementos: una ruta vieja (`<rte>`) encima del
track grabado (`<trk>`), varios tracks (multicourse), waypoints sueltos. `GpxKml.parse` aplana
todos los elementos en **una sola lista**, en el orden del fichero: la línea salta de los puntos de
ruta a los del track, o de un track al siguiente. La carta dibujaba el salto (un zigzag que cruza
media provincia) y las paradas salían en el orden equivocado.

Es el «Route Repair» del asistente de DMD2 («¿Importaste un GPX con puntos de ruta faltantes o
rotos? El asistente lo reconstruye en una ruta limpia y navegable»), en la escala de KoveNav: sin
asistente, sin preview — la reparación ocurre en la importación y deja su línea en el log.

## Las cuatro reglas (`core/RouteRepair.kt`, puro, JVM-testeable)

1. **Cortar**: la lista se corta en las **fronteras de elemento** (`GpxKml.Kind`: `<rte>` junto a
   `<trk>`, un track junto al siguiente) y, **dentro de un track grabado**, donde dos puntos
   consecutivos superan `JUMP_M = 2000 m` (un hueco entre tracks, no un paso). Una ruta
   planificada (`<rte>`) separa sus `rtept` a kilómetros y eso **no es un hueco**: el campo
   2026-12-28 importó `01_Vinedos_y_Pisuerga.gpx` (7 `rtept` a km, lazo cerrado) con la regla
   vieja de saltos y quedó en 1 parada.
2. **Elegir**: el segmento de **camino más largo** es la línea de verdad (el track denso que el
   rider grabó, no los puntos de ruta viejos que venían encima); empate, el de más puntos. El resto
   se descarta y el log dice cuántos.
3. **Deduplicar**: puntos consecutivos a menos de `DUP_M = 5 m` son ruido del GPS o rtepts
   repetidos; se tiran.
4. **Enderezar**: si el camino del segmento supera `ZIGZAG_RATIO = 3` veces la recta inicio→fin,
   los puntos van fuera de orden y una **cadena codiciosa por el vecino más cercano** (desde el
   primer punto, determinista) los recompone — sólo si el camino resultante es estrictamente más
   corto **y** el segmento es un track grabado (`Kind.TRK`) o trae coordenadas repetidas antes de
   dedup (la firma del fichero desordenado). Una ruta planificada en orden no se reordena nunca:
   su orden es el diseño del rider. Un **bucle cerrado** (inicio = fin) no es zigzag: reordenar un
   lazo lo rompe. Por encima de `MAX_REORDER = 2000` puntos no se reordena (O(n²); un track denso
   no zigzaguea).

## El cableado (`GpxKml.stopsOfText`, la única puerta de importación)

`ShareImportActivity` (el portal compartido / abrir fichero) es el único llamante. El pipeline pasa
a ser `parse` → **`RouteRepair.repair`** → `simplify` → `routeOf`:

- La reparación actúa sólo si el resultado es **estructural** (`structural`: más de un segmento o
  zigzag enderezado). Una importación sana — una línea, con ruido de duplicados dentro — **no se
  toca**: `routeOf` ya deduplica las coordenadas exactas y no hay forma que enderezar.
- Cada reparación deja **una línea en el log** (norma dura 5, área `route`): «ruta reparada:
  elegido el segmento de 62.3 km (5004 punto(s)); descartados 54 punto(s) de 1 segmento(s); 3
  duplicado(s) fuera; zigzag enderezado».
- La línea reparada es la que se publica como envolvente (`OsmRoute.publish`) y la que dibujan la
  carta del móvil y la TFT: el zigzag desaparece de las dos superficies a la vez (norma dura 3).

## Qué **no** hace (a propósito)

- **No hay preview ni asistente**: DMD2 muestra la reconstrucción y el rider confirma; aquí la
  confirmación es la carta del log y el diálogo Añadir/Sustituir de siempre. Un wizard de preview
  sería tajada aparte.
- **No reordena tracks densos** (`MAX_REORDER`): un track grabado punto a punto no zigzaguea, y
  reordenar miles de puntos GPS destruye la secuencia temporal (la velocidad, la altimetría).
- **No toca la escritura**: la reparación ocurre **antes** de `routeOf`; toda escritura de ruta
  sigue pasando por `RouteOps` (norma dura 6).
- **No repara rutas ya guardadas**: sólo la importación. Una ruta guardada con zigzag se importa
  de nuevo o se arregla a mano (futuro).

## Tests

`RouteRepairTest` (11, JVM): línea sana intacta; rte+trk se queda el track; duplicados dentro de un
segmento no cambian la forma (`structural == false`); zigzag enderezado (cadena por el vecino más
cercano); bucle cerrado no es zigzag; el hueco corta segmentos; el duplicado de 4.9 m fuera y el de
100 m dentro; lista vacía; un punto; por encima del tope no se reordena; la línea del log nombra lo
que cambió. Los puntos se construyen sobre un meridiano con el radio de `Geo`, así que los pasos se
dan en metros y la distancia del test es la que el rider leería en la carta.

`Geo` (`core/Geo.kt`) es la mesa compartida de distancias: `PanelLayers` (km) y `PoiSearch` (m)
llevaban cada una su haversina privada; ahora leen una sola fórmula con un solo radio.

## Pendiente

- `[campo]` importar un GPX de editor con rte+trk y ver la carta sin zigzag + la línea del log.
- Preview de la reconstrucción antes de escribir (tajada aparte, con aprobación).