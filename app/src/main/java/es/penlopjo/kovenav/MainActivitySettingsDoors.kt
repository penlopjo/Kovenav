package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveRuntime
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.RouteFamily
import es.penlopjo.kovenav.core.RouteLine
import es.penlopjo.kovenav.core.RouteType
import es.penlopjo.kovenav.core.RoadPois
import es.penlopjo.kovenav.core.Telemetry
import es.penlopjo.kovenav.core.TftPreview
import es.penlopjo.kovenav.ui.theme.KovePanelAlpha
import es.penlopjo.kovenav.wifi.WifiProbe
import es.penlopjo.kovenav.wifi.isAutoMirror
import es.penlopjo.kovenav.wifi.setAutoMirror

/**
 * Puertas de la forma Ajustes: el bloque de ruta, los interruptores, las filas de POI, el grupo
 * de telemetría, el preview de la TFT y el slider de transparencia. Divorciadas de
 * `MainActivity.kt` por la norma dura 9 (una superficie, un fichero): el cuerpo, las líneas de
 * log y las claves de prefs se mueven palabra por palabra, y `PhoneUi` las llama por los mismos
 * lambdas de siempre.
 */

// El bloque **Tipo de ruta** y el interruptor `Alternativas` de la forma Ajustes: el
// tipo se aplica a las `RoutingOptions` del SDK, y el mapa recolecta el Flow y
// recompute la ruta guiada (ver MapPreviewActivity). El bloque es de una sola
// opción, así que se guarda la clave del tipo, no dos boleanos.
internal fun MainActivity.routeTypeDoor(t: RouteType) {
    if (RouteFamily.typesEnabled(KoveState.legalPathsOnly.value)) {
        KoveState.setRouteType(t)
        prefs.edit().putString(MainActivity.KEY_ROUTE_TYPE, t.key).apply()
    } else {
        // OFFROAD: las dos esclusas son mandos del SDK, y el servidor público medido las
        // ignora, así que la fila no escribe la preferencia: la razón se escribe en el log.
        KoveLog.add("ruta", "tipo ${t.label} desactivado: ${RouteFamily.reasonDisabled(true)}")
    }
}

internal fun MainActivity.showAltDoor(on: Boolean) {
    KoveState.showAltRoutes.value = on
    prefs.edit().putBoolean(MainActivity.KEY_SHOW_ALT, on).apply()
    KoveLog.add("ruta", "líneas alternativas ${if (on) "encendidas" else "apagadas"}")
}

// El interruptor **Rutas solo por caminos legales**: la elección se persiste, y es la
// familia entera (`RouteFamily.engineOf`): off = el SDK de Google, on = el router OSM, la
// única puerta que mete un `track` y un camino legal en la carretera.
internal fun MainActivity.legalPathsDoor(on: Boolean) {
    KoveState.setLegalPathsOnly(on, "Ajustes")
    prefs.edit().putBoolean(MainActivity.KEY_LEGAL_PATHS, on).apply()
}

// Las filas **POI en la línea de ruta** de Ajustes: el tick escribe el único Flow de las
// categorías (`roadPoiCats`), que manda la búsqueda del corredor (`MapPreviewActivity` lo
// recolecta con `combine(route, roadPoiCats)`, así que no hay que refrescar aquí) y lo que
// la línea de la izquierda pinta. Una línea de log por cambio, en las palabras que el
// rider lee, y la misma clave de prefs que el tick del panel (`TftUiOps.poiCat`).
internal fun MainActivity.linePoiDoor(key: String, on: Boolean) {
    val next = if (on) KoveRuntime.roadPoiCats.value + key else KoveRuntime.roadPoiCats.value - key
    KoveRuntime.roadPoiCats.value = next
    prefs.edit().putString(MainActivity.KEY_POI_CATS, next.joinToString(",")).apply()
    val cat = RoadPois.CATS.firstOrNull { it.key == key }
    KoveLog.add(
        "pois",
        "línea de ruta ${if (on) "activada" else "apagada"}: ${cat?.label ?: key} · " +
            RouteLine.kindsLabel(next),
    )
}

// **El grupo Telemetría de Ajustes** (A35, la petición del rider del 2026-11-27): una bandera
// por fila de la carta (`Bat`, `Aut`, `Comb`). Las dos superficies leen el mismo Flow, y la regla
// de qué filas se pintan vive en `core/Telemetry.kt` (norma dura 3). La carta es **superficie de
// solo lectura**: no registra clave de anillo (norma dura 2).
internal fun MainActivity.telemetryDoor(key: String, on: Boolean) {
    val next = if (on) KoveState.telemetryFlags.value + key else KoveState.telemetryFlags.value - key
    KoveState.telemetryFlags.value = next
    prefs.edit().putString(MainActivity.KEY_TELEMETRY, next.joinToString(" ")).apply()
    KoveLog.add("ajustes", Telemetry.stateLine(next))
}

// El preview de la TFT: la bandera manda la publicación del frame del pintado, y al cerrar
// el preview el bitmap se borra (la caja no muestra un frame de una guía que ya no se está
// mirando, y el bitmap de 300x512 no se queda vivo en el proceso).
internal fun MainActivity.tftPreviewDoor(on: Boolean) {
    KoveState.tftPreviewOn.value = on
    prefs.edit().putBoolean(MainActivity.KEY_TFT_PREVIEW, on).apply()
    if (!on) {
        KoveState.tftPreview.value = null
        KoveState.tftStatusLine.value = ""
    }
    KoveLog.add(
        "tft-preview",
        "preview del pintado ${if (on) "on (cada ${TftPreview.BEATS} frames, media resolución)" else "off"}",
    )
}

// El slider **Transparencia de las cartas** de Ajustes: el alfa lo escribe la mesa de
// diseño, y el móvil (`kovePal`) y la TFT pintada (`kovePalInt`) leen el mismo Flow, así
// que aquí solo se persiste lo que la mesa ya escribió.
internal fun MainActivity.panelAlphaDoor(t: Int) {
    val v = t.coerceIn(0, KovePanelAlpha.MAX)
    if (v != KoveState.panelTransparency.value) {
        KoveState.panelTransparency.value = v
        KoveLog.add(
            "carta",
            "la transparencia de las cartas queda en $v % (0 es la carta opaca; 80 deja la carretera casi entera detrás)",
        )
    }
    prefs.edit().putInt(MainActivity.KEY_PANEL_ALPHA, v).apply()
}

internal fun MainActivity.toggleNightDoor() {
    val on = !KoveState.nightMode.value
    KoveState.nightMode.value = on
    prefs.edit().putBoolean(MainActivity.KEY_NIGHT, on).apply()
    KoveLog.add("TFT", "estilo de mapa ${if (on) "nocturno" else "diurno"}")
}

internal fun MainActivity.toggleAutoDoor() {
    val on = !WifiProbe.isAutoMirror()
    WifiProbe.setAutoMirror(on)
    prefs.edit().putBoolean(MainActivity.KEY_AUTO, on).apply()
}