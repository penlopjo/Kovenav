# Biblioteca de rutas y favoritos (Todo T1.2)

Hoy `RouteStore` guarda **una** carta; la biblioteca guarda **varias rutas con nombre** y los
**lugares favoritos**. Desde 2026-12-26 vive en la pantalla única «Rutas y tracks» del menú:
la búsqueda (`ui/PhoneUiRoutesSearch.kt`) trae el `★`/`☆` de cada resultado y la teja
**«Favoritos»** de su fila de chips (pedida del rider «al igual que gasolineras»), que abre la
lista de lugares guardados. Los favoritos se pidieron «guardarse en ningún sitio»: sí se guardan
(en `filesDir/kovenav-library.json`); la lista sólo se veía con el campo vacío, así que ahora la
abre una teja a la vista. La biblioteca (`ui/PhoneUiRoutesLibrary.kt`) guarda las **rutas** con
nombre; la lista de favoritos no se pinta dos veces.

## Dónde vive cada regla

- **`core/RouteLibrary.kt` (puro, testeable)**: el modelo (`LibraryEntry {id, name, savedAt,
  stops}`, `Favorite {name, placeId, lat, lng}`), codificar/decodificar JSON y las **reglas de
  nombre**:
  - guardar con un nombre ya usado **sustituye** paradas y fecha y la entrada **se queda su id y
    su nombre originales** (lo que apuntaba a ella sigue apuntando; el nombre se cambia con
    `Renombrar`, no con una segunda guardadura);
  - **renombrar a un nombre ya usado no hace nada** (la biblioteca vuelve igual y el log lo dice);
  - los favoritos **clavean por nombre**: el mismo nombre sustituye;
  - el `★` compara por **clave** (`placeId`), no por nombre: el mismo sitio buscado con dos
    palabras lleva la misma clave.
  Las pruebas viven en `RouteLibraryTest` (ida y vuelta, duplicados, corrupto, renombrar,
  favoritos).
- **`core/RouteLibraryStore.kt` (Android)**: la persistencia en `filesDir/kovenav-library.json`
  con **escritura atómica** (temporal + renombre: un proceso muerto a mitad deja la biblioteca de
  antes, no la mitad). **Un fichero corrupto es una biblioteca vacía y una línea de log**, nunca
  un crash y nunca un borrón: el fichero no se toca (la misma regla que `RouteStore.load` con la
  carta). El estado se publica en `RouteLibraryStore.data` (`StateFlow`): la pantalla de la
  biblioteca y la de búsqueda leen el **mismo** Flow (norma dura 3: la pantalla no guarda la
  biblioteca, la lee).
- **Las puertas de la carta pasan por `RouteOps`** (norma dura 6): `Cargar` registra las
  coordenadas de la entrada y sustituye la carta por `RouteOps.replaceRoute(ctx, stops, "la
  biblioteca")` (`RouteLibraryStore.loadIntoCard`); un favorito se añade por la puerta de siempre
  (`addToRouteDoor` → `RouteOps.appendWp`). La biblioteca **no** escribe la carta por su cuenta.
  Si hay una guía en marcha, `replaceRoute` se niega con su línea (T0.3).
- **Las puertas del menú** viven en `MainActivityLibraryDoors.kt` (norma dura 9: una línea sobre el
  store cada una) y se registran en `PhoneUiActions`; cada una dice su línea de log en
  `RouteLibraryStore` (norma dura 5), con el tag `biblioteca`.

## Claves del anillo (sólo de teléfono)

El menú **nunca se espeja**, así que las claves de la biblioteca son sólo de teléfono (la TFT no
las pinta y `tools/ring-keys.ps1` no escanea `ui/PhoneUi*.kt`):

- `SECTION_LIBRARY`, `LIB_NAME` (campo del nombre, puerta de teclado), `LIB_SAVE` (`Guardar la
  carta actual`, registrada **siempre**: sin ruta o sin nombre la puerta lo dice en el log).
- Por entrada: `lib/load::id`, `lib/ren::id`, `lib/gpx::id`, `lib/del::id`; con la confirmación
  del `✕` abierta la fila es `lib/del-no::id` + `lib/del-yes::id`; renombrando, es
  `lib/ren-field::id` + `lib/ren-save::id` + `lib/ren-cancel::id`. `rowsOfLibrary` describe la
  fila **como está pintada**, así que el anillo nunca pisa un botón que no está ahí.
- Favoritos y resultados: `fav::nombre` + `fav-del::nombre` por fila de favorito
  (`rowsOfFavorites`), y `res-fav::placeId` es el `★` de la fila de un resultado
  (`rowsOfResults(…, favRung = true)`). El botón `Añadir` de la fila de resultado **no** lleva
  clave: es la pulsación de la fila (`res::…`), y el anillo camina la fila en la que está pintado.

## El rider lo ve así

- **Main → Rutas y tracks → biblioteca**: arriba «Guardar la ruta actual» (nombre + `Guardar`); abajo las
  rutas guardadas con su fecha («guardada 22/12/2026 · 3 parada(s)») y sus botones `Cargar`,
  `Renombrar`, `GPX`, `✕`. El `✕` pregunta («¿Borrar «Casa»? No / Sí») — borrar una entrada
  guardada **no** borra la carta que el rider está mirando (para eso está `Vaciar`).
- **Buscar lugar → teja «Favoritos»**: la lista vive aquí (pulsar el nombre = añadir al track,
  ✕ = quitar; pulsar la teja otra vez, o escribir, o pulsar otra teja, la cierra). Cada resultado
de la búsqueda lleva `★`/`☆` (guardar/quitar de favoritos) junto a `+`.
- **GPX**: el botón `GPX` de una entrada exporta su ruta y abre la hoja para compartirla (la misma
  puerta que la exportación de la carta). Sólo entran las paradas con coordenadas guardadas; si no
  las hay, el log lo dice.

## Lo que falta

- **[campo]** Probar guardar/cargar/renombrar/borrar y el `★` con el rider (la fila de la tabla de
  `Todo.md` se queda `[ ]` hasta ese [campo], como T0.6 y T1.1).