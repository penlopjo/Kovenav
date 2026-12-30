package es.penlopjo.kovenav.core

import kotlinx.coroutines.flow.MutableStateFlow

/**
 * El pan del dedo pausa al seguidor (queja del rider 2026-12-29, b38) y la pausa solo la suelta
 * el botón de centrado `◎` (pedido del mismo día: «hasta pulsar el botón de centrado»).
 *
 * **Vive en core, no en un `remember`**, porque la leen dos cámaras: la carta OSM
 * (`PhoneOsm`, que mueve el centro del `MapView` con [MapCentre.osmFollowStep]) y la cámara
 * heading-up de la guía del router (`MapPreviewActivity`, que re-centra en cada tick de
 * `osmGuidance`). Con la pausa en un estado local de Compose, la cámara de la guía la ignoraba:
 * el rider hacía pan y el mapa volvía solo bajo el dedo, con la flecha clavada en el centro
 * (rider 2026-12-30: «si muevo el mapa la flecha se mantiene en el mismo sitio»). Una regla de
 * estado vive en `KoveState`/core o en un objeto como este, nunca en un layout (norma dura 3).
 *
 * **Una línea por puerta** (norma dura 5): [set] escribe qué puerta pausó o rearmó, en las
 * palabras que el rider lee en el log de campo.
 */
object FollowPause {

    /** `true` desde un pan hasta el botón de centrado; ambas cámaras la leen. */
    val paused = MutableStateFlow(false)

    /** Pone la pausa desde la puerta que la manda: el pan del dedo pausa, el `◎` rearma. El log
     *  dice cuál de las dos fue, porque sin línea de campo una pausa no se puede comprobar. */
    fun set(on: Boolean, from: String) {
        if (paused.value == on) return
        paused.value = on
        KoveLog.add(
            "mapa",
            if (on) "$from: el seguidor se pausa hasta que pulses el boton de centrado"
            else "$from: el seguidor se rearma tras el pan",
        )
    }
}