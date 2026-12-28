package es.penlopjo.kovenav.core

import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Todo T0.4: un fix de GPS con lo que las funciones del rider necesitan y `LatLng` no
 * lleva: velocidad, rumbo, precisión y hora. Lo escribe `nav/RideLocationSource` mientras
 * tiene usuarios; **el último fix se queda** cuando el último usuario se va, porque T1.5
 * (amanecer/anochecer) lee la **última posición** y `timeMs` dice qué tan vieja es.
 *
 * `speedMps` y `bearingDeg` llevan `-1` cuando el fix no los trae (Android los marca
 * así): la regla que decide qué rumbo vale vive en [carriedBearing], no en el layout.
 */
data class RideFix(
    val lat: Double,
    val lng: Double,
    val speedMps: Float,
    val bearingDeg: Float,
    val accuracyM: Float,
    val timeMs: Long,
)

/**
 * La fuente de posición de la app: un fix por callback de GPS, `null` hasta el primero.
 * No pisa a [KoveState.position] (ése es el punto pegado a la carretera que usan la
 * cámara y el radar, y durante la guía lo manda el SDK): [rideFix] es el GPS crudo con
 * velocidad y rumbo, la fuente de T1.5, T2.1, T2.2, T2.6 y T2.7.
 */
val rideFix = MutableStateFlow<RideFix?>(null)

/** La velocidad por encima de la cual el rumbo de un fix se fía (m/s ≈ 5,4 km/h): un fix
 *  parado reporta la dirección del último movimiento, que es ruido para una flecha. */
const val MOVING_MPS = 1.5f

/**
 * El rumbo que lleva un fix: el propio cuando la velocidad dice que el rider se mueve y
 * el fix trae rumbo, **el último válido cuando está parado** (Todo T0.4: parado conserva
 * el último), `-1` cuando aún no hay ninguno. Pura, para que la prueba JVM la camine.
 */
fun carriedBearing(fixSpeed: Float, fixBearing: Float, lastValidBearing: Float): Float =
    if (fixSpeed > MOVING_MPS && fixBearing >= 0f) fixBearing else lastValidBearing

/** La velocidad por encima de la cual un fix con rumbo ya gira la carta (m/s ≈ 1,8 km/h):
 * por debajo, el rumbo crudo es ruido de un GPS parado. */
const val WALKING_MPS = 0.5f

/**
 * El rumbo que lleva la cámara del mapa: **heading-up con el rumbo del GPS**, con guía o sin
 * ella. La queja del campo (2026-12-26) canceló la decisión 5a («norte arriba fuera de guía»):
 * sin destino, con seguimiento del GPS, la carta seguía la posición pero no giraba. El rumbo
 * sale del GPS crudo con la misma regla de la flecha y del follow del panel ([carriedBearing]);
 * parado o con un proveedor que no manda rumbo, con guía gira el rumbo de la ruta
 * ([routeBearing]) y sin él se conserva el último rumbo válido. Sin rumbo válido queda 0, no
 * −1: una cámara con rumbo −1 giraría a los cuarenta grados al primer fotograma.
 * Pura, para que la prueba JVM la camine.
 */
fun mapHeadingBearing(
    guiding: Boolean,
    fix: RideFix?,
    lastValidBearing: Float,
    routeBearing: Float? = null,
): Float {
    // Un rumbo válido a paso de andar ya gira la carta, con guía o sin ella: medido 2026-12-23,
    // fix a 1,1 m/s con rumbo crudo 90 que MOVING_MPS (1,5) descartaba y la carta se quedaba al
    // norte con el seguimiento hecho. En la moto manda el GPS; parado, o con un proveedor que no
    // manda rumbo (medido el mismo día: escritorio con 0,1 m/s y rumbo crudo −1), con guía gira
    // el rumbo de la ruta ([routeBearing]) y, sin él, se conserva el último rumbo válido.
    if (fix != null && fix.speedMps > WALKING_MPS && fix.bearingDeg >= 0f) return fix.bearingDeg
    // El rumbo de la ruta solo entra con guía: sin destino no hay camino que imite, y el último
    // rumbo válido es lo que conserva la carta cuando el GPS se para.
    val b = (if (guiding) routeBearing else null)
        ?: carriedBearing(fix?.speedMps ?: 0f, fix?.bearingDeg ?: -1f, lastValidBearing)
    return if (b < 0f) 0f else b
}

/**
 * El rumbo de un fix cuando el proveedor no lo manda: el rumbo del segmento entre este fix y el
 * anterior, sólo si el punto se movió lo suficiente para fiarse del bearing calculado (un fix
 * parado con ruido del GPS giraría la carta a cualquier lado). Medido 2026-12-23 en el campo:
 * el FusedLocation del teléfono mandaba fix con rumbo crudo −1 mientras se hacia el seguimiento,
 * y sin rumbo el heading-up nunca despegaba («seguimiento sí, giro no»). Pura, para que la
 * prueba JVM la camine.
 */
fun fallbackBearing(prev: Pair<Double, Double>?, cur: Pair<Double, Double>, minKm: Double = 0.003): Float {
    val p = prev ?: return -1f
    if (RoadPois.km(p, cur) < minKm) return -1f
    return RoadPois.bearing(p, cur).toFloat()
}