package es.penlopjo.kovenav

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.ContactsContract
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveRuntime
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.NightPreference
import es.penlopjo.kovenav.core.RouteFamily
import es.penlopjo.kovenav.core.RouteLine
import es.penlopjo.kovenav.core.RouteOps
import es.penlopjo.kovenav.core.RouteType
import es.penlopjo.kovenav.core.RoadPois
import es.penlopjo.kovenav.core.Telemetry
import es.penlopjo.kovenav.core.nextNightPreference
import es.penlopjo.kovenav.core.rideFix
import es.penlopjo.kovenav.ride.SosSender
import es.penlopjo.kovenav.ride.SosService
import es.penlopjo.kovenav.ui.theme.KovePanelAlpha
import es.penlopjo.kovenav.wifi.WifiProbe
import es.penlopjo.kovenav.wifi.isAutoMirror
import es.penlopjo.kovenav.wifi.setAutoMirror
import androidx.core.content.ContextCompat
import androidx.core.content.edit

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
        prefs.edit { putString(MainActivity.KEY_ROUTE_TYPE, t.key) }
    } else {
        // OFFROAD: las dos esclusas son mandos del SDK, y el servidor público medido las
        // ignora, así que la fila no escribe la preferencia: la razón se escribe en el log.
        KoveLog.add("ruta", "tipo ${t.label} desactivado: ${RouteFamily.reasonDisabled(true)}")
    }
}

internal fun MainActivity.showAltDoor(on: Boolean) {
    KoveState.showAltRoutes.value = on
    prefs.edit { putBoolean(MainActivity.KEY_SHOW_ALT, on) }
    KoveLog.add("ruta", "líneas alternativas ${if (on) "encendidas" else "apagadas"}")
}

// El interruptor **Rutas solo por caminos legales**: la elección se persiste, y es la
// familia entera (`RouteFamily.engineOf`): off = el SDK de Google, on = el router OSM, la
// única puerta que mete un `track` y un camino legal en la carretera.
internal fun MainActivity.legalPathsDoor(on: Boolean) {
    KoveState.setLegalPathsOnly(on, "Ajustes")
    prefs.edit { putBoolean(MainActivity.KEY_LEGAL_PATHS, on) }
}

// El interruptor **Caída y SOS** (Todo T2.2): escribe el único Flow (`KoveState.sosEnabled`),
// lo persiste y arranca o para la vigilancia. Una línea de log por cambio, en las palabras que
// el rider lee. Sólo móvil (sin clave de anillo): es un control crítico de seguridad y no debe
// pulsarse desde el manillar.
internal fun MainActivity.toggleSosDoor() {
    val on = !KoveState.sosEnabled.value
    KoveState.sosEnabled.value = on
    prefs.edit { putBoolean(MainActivity.KEY_SOS_ENABLED, on) }
    if (on) {
        SosService.start(this)
        requestSosPerms()
    } else {
        SosService.stop(this)
    }
    KoveLog.add(
        "sos",
        if (on) "vigilancia de caída encendida (SOS tras 30 s de cuenta atrás)" else "vigilancia de caída apagada",
    )
}

// El interruptor **Mensajes en la TFT** (Todo T2.5): escribe el único Flow
// (`KoveState.messageSenderEnabled`) y lo persiste. Una línea de log por cambio, en las
// palabras que el rider lee. Sólo móvil (sin clave de anillo): el panel nunca pinta Ajustes.
// El texto del mensaje nunca pasa por aquí: sólo se enciende o apaga el remitente.
internal fun MainActivity.toggleMessageSenderDoor() {
    val on = !KoveState.messageSenderEnabled.value
    KoveState.messageSenderEnabled.value = on
    prefs.edit { putBoolean(MainActivity.KEY_MESSAGE_SENDER, on) }
    KoveLog.add(
        "mensaje",
        if (on) "remitente en TFT encendido (WhatsApp, Telegram y SMS; sólo el remitente)" else "remitente en TFT apagado",
    )
}

// El interruptor **Curvas peligrosas** (Todo T2.6): escribe el único Flow
// (`KoveState.curveAlertEnabled`) y lo persiste; `CurveWatcher` lee el Flow (no hay servicio que
// arrancar). Una línea de log por cambio, en las palabras que el rider lee. Sólo móvil (sin
// clave de anillo): el panel nunca pinta Ajustes.
internal fun MainActivity.toggleCurveAlertDoor() {
    val on = !KoveState.curveAlertEnabled.value
    KoveState.curveAlertEnabled.value = on
    prefs.edit { putBoolean(MainActivity.KEY_CURVE_ALERT, on) }
    KoveLog.add(
        "curva",
        if (on) "aviso de curvas encendido (voz y buecer en curvas cerradas de la ruta)" else "aviso de curvas apagado",
    )
}

// El interruptor **Aviso de velocidad** (Todo T2.6): escribe el único Flow
// (`KoveState.speedAlertEnabled`) y lo persiste; `NavCoordinator` lo lee y pone o quita los
// umbrales del SDK. Una línea de log por cambio, en las palabras que el rider lee. Sólo móvil
// (sin clave de anillo). Sólo con guía del SDK: con caminos legales el ajuste lo dice.
internal fun MainActivity.toggleSpeedAlertDoor() {
    val on = !KoveState.speedAlertEnabled.value
    KoveState.speedAlertEnabled.value = on
    prefs.edit { putBoolean(MainActivity.KEY_SPEED_ALERT, on) }
    KoveLog.add(
        "velocidad",
        if (on) "aviso de velocidad encendido (exceso leve 15%, grave 30% por encima del límite)" else "aviso de velocidad apagado",
    )
}

// El interruptor **Guarda de la ruta** (Todo Fase D, D1): escribe el único Flow
// (`KoveState.trackGuardEnabled`) y lo persiste; `TrackWatcher` lee el Flow (no hay servicio que
// arrancar). Una línea de log por cambio, en las palabras que el rider lee. Sólo móvil (sin
// clave de anillo): el panel nunca pinta Ajustes. Sólo sin guía: con la del SDK o la del router
// OSM los avisos son los de siempre.
internal fun MainActivity.toggleTrackGuardDoor() {
    val on = !KoveState.trackGuardEnabled.value
    KoveState.trackGuardEnabled.value = on
    prefs.edit { putBoolean(MainActivity.KEY_TRACK_GUARD, on) }
    KoveLog.add(
        "ruta",
        if (on) "guarda de la ruta encendido (voz y buecer al salir de la ruta o ir en dirección contraria, sin guía)" else "guarda de la ruta apagado",
    )
}

// El interruptor **Avisos AEMET** (Todo Fase D, D2): escribe el único Flow
// (`KoveState.aemetAlertsEnabled`) y lo persiste; `AemetAlertWatcher` lee el Flow. Una línea de
// log por cambio, en las palabras que el rider lee. Sólo móvil (sin clave de anillo): el panel
// nunca pinta Ajustes. Sólo España por ahora: es el primer «módulo por país».
internal fun MainActivity.toggleAemetAlertsDoor() {
    val on = !KoveState.aemetAlertsEnabled.value
    KoveState.aemetAlertsEnabled.value = on
    prefs.edit { putBoolean(MainActivity.KEY_AEMET_ALERTS, on) }
    KoveLog.add(
        "avisos",
        if (on) "avisos AEMET encendidos (carta y voz con los avisos que pisan la ruta, España)" else "avisos AEMET apagados",
    )
}

/** Pide los dos permisos en tiempo de ejecución que el SOS necesita: `SEND_SMS`
 *  (enviar el mensaje) y `READ_CONTACTS` (leer el número del contacto elegido con
 *  el selector del sistema). Sólo pregunta los que no están concedidos; el resultado
 *  lo registra `permissionLauncher`. Se llama al encender la vigilancia, para que el
 *  SOS trovi listo cuando de verdad haga falta. */
private fun MainActivity.requestSosPerms() {
    val needed = listOf(Manifest.permission.SEND_SMS, Manifest.permission.READ_CONTACTS)
        .filter { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }
    if (needed.isNotEmpty()) permissionLauncher.launch(needed.toTypedArray())
}

// El selector del sistema de contactos del SOS (Todo T2.2): abre el selector de
// números; el resultado lo trata `sosContactLauncher` (MainActivity). Sin selector
// instalado se registra y no abre nada.
internal fun MainActivity.pickSosContactDoor() {
    val intent = Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI)
    runCatching { sosContactLauncher.launch(intent) }.onFailure {
        KoveLog.add("sos", "no hay selector de contactos en el teléfono")
    }
}

// El botón «Probar» (Todo T2.2): manda un SMS de verdad, con la marca «PRUEBA», a
// los contactos guardados. Una prueba que no manda nada no es una prueba. Necesita
// fix de GPS (el mensaje lleva ubicación); sin él, registra y no manda nada. El envío
// y su log los hace `SosSender.sendSms` (teléfonos enmascarados).
internal fun MainActivity.testSosDoor() {
    val fix = rideFix.value
    if (fix == null) {
        KoveLog.add("sos", "prueba sin enviar: no hay fix GPS ahora mismo")
        return
    }
    SosSender.sendSms(this, fix.lat, fix.lng, test = true)
}

// Las filas **POI en la línea de ruta** de Ajustes: el tick escribe el único Flow de las
// categorías (`roadPoiCats`), que manda la búsqueda del corredor (`MapPreviewActivity` lo
// recolecta con `combine(route, roadPoiCats)`, así que no hay que refrescar aquí) y lo que
// la línea de la izquierda pinta. Una línea de log por cambio, en las palabras que el
// rider lee, y la misma clave de prefs que el tick del panel (`TftUiOps.poiCat`).
internal fun MainActivity.linePoiDoor(key: String, on: Boolean) {
    val next = if (on) KoveRuntime.roadPoiCats.value + key else KoveRuntime.roadPoiCats.value - key
    KoveRuntime.roadPoiCats.value = next
    prefs.edit { putString(MainActivity.KEY_POI_CATS, next.joinToString(",")) }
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
    prefs.edit { putString(MainActivity.KEY_TELEMETRY, next.joinToString(" ")) }
    KoveLog.add("ajustes", Telemetry.stateLine(next))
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
    prefs.edit { putInt(MainActivity.KEY_PANEL_ALPHA, v) }
}

/**
 * **La puerta única del modo noche** (Todo T1.5): cicla el modo `Día → Noche → Auto`, lo persiste
 * y lo loga. Las tres puertas que escribían `nightMode` directamente (`toggleNightDoor`,
 * `MapPreviewCompose` y `TftUiOps.night`) entran aquí. El valor **efectivo** (`nightMode`) no se
 * escribe aquí: lo deriva [es.penlopjo.kovenav.core.NightWatcher] del modo (norma dura 3: las
 * puertas escriben el modo, el watcher escribe el valor; una mesa, dos superficies).
 */
internal fun cycleNightMode(ctx: Context) {
    val next = nextNightPreference(KoveState.nightPreference.value)
    KoveState.nightPreference.value = next
    RouteOps.prefs(ctx).edit { putInt(MainActivity.KEY_NIGHT_MODE, next.ordinal) }
    KoveLog.add(
        "noche",
        "estilo de mapa: ${when (next) {
            NightPreference.DIA -> "diurno"
            NightPreference.NOCHE -> "nocturno"
            NightPreference.AUTO -> "automático (sigue al sol)"
        }}",
    )
}

internal fun MainActivity.toggleNightDoor() {
    cycleNightMode(this)
}

internal fun MainActivity.toggleAutoDoor() {
    val on = !WifiProbe.isAutoMirror()
    WifiProbe.setAutoMirror(on)
    prefs.edit { putBoolean(MainActivity.KEY_AUTO, on) }
}