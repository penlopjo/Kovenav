package es.penlopjo.kovenav.core

import com.google.android.libraries.navigation.SpeedAlertOptions
import com.google.android.libraries.navigation.SpeedAlertSeverity

/**
 * El aviso de velocidad (Todo T2.6): la regla **pura** y los umbrales del SDK.
 *
 * El Navigation SDK (8.1.0, comprobado en su javadoc) llama a
 * `SpeedingListener.onSpeedingUpdated` con el **porcentaje por encima del límite de velocidad**
 * y la severidad: `NONE` cuando no hay exceso (porcentaje 0) o cuando el límite o la velocidad
 * son desconocidos (porcentaje -1), y `MINOR`/`MAJOR` según los umbrales de
 * `SpeedAlertOptions`. La regla de aquí: sólo se avisa en **escalada** (NONE→MINOR→MAJOR); la
 * misma severidad no se repite (el SDK llama continuamente) y `NONE` reinicia, para que el
 * próximo exceso vuelva a avisar. «Un aviso por escalada» es el equivalente del «un aviso por
 * curva» de T2.6: el episodio `velocidad:<severidad>` de [RideAlerter] lo dice una sola vez.
 *
 * Los umbrales (porcentaje por encima del límite, y el exceso continuado que escala a `MAJOR`)
 * se **ajustan en campo** ([campo], Todo T2.6): los valores por defecto son 15 % / 30 % / 20 s.
 * Sólo con guía del SDK: sin la guía del SDK —o con caminos legales, que lo dice el ajuste— el
 * SDK no guía velocidad y esta regla no llega a dispararse.
 */
object SpeedAlert {

    /** Porcentaje por encima del límite que dispara `MINOR`. Se ajusta en campo ([campo]). */
    const val MINOR_PCT = 15f

    /** Porcentaje por encima del límite que dispara `MAJOR`. Se ajusta en campo ([campo]). */
    const val MAJOR_PCT = 30f

    /** Segundos de exceso continuado que escalan a `MAJOR` aunque no se llegue a [MAJOR_PCT]. */
    const val UPGRADE_SECONDS = 20.0

    /** Los umbrales para `Navigator.setSpeedAlertOptions` (`null` apaga los avisos del SDK). */
    fun options(): SpeedAlertOptions = SpeedAlertOptions.Builder()
        .setSpeedAlertThresholdPercentage(SpeedAlertSeverity.MINOR, MINOR_PCT)
        .setSpeedAlertThresholdPercentage(SpeedAlertSeverity.MAJOR, MAJOR_PCT)
        .setSeverityUpgradeDurationSeconds(UPGRADE_SECONDS)
        .build()

    /** Si este callback debe avisar: sólo en escalada (la severidad sube). La misma severidad
     *  no se repite; `NONE` nunca avisa (reinicia la memoria del watcher). */
    fun shouldWarn(severity: SpeedAlertSeverity, last: SpeedAlertSeverity): Boolean =
        severity != SpeedAlertSeverity.NONE && severity.ordinal > last.ordinal

    /** La palabra del log, en las palabras que lee el rider. */
    fun word(severity: SpeedAlertSeverity): String = when (severity) {
        SpeedAlertSeverity.MINOR -> "leve"
        SpeedAlertSeverity.MAJOR -> "grave"
        SpeedAlertSeverity.NONE -> "sin aviso"
    }

    /** La voz (corta, detrás de la guía de giro del SDK). */
    fun voice(severity: SpeedAlertSeverity): String = when (severity) {
        SpeedAlertSeverity.MINOR -> "Límite de velocidad superado"
        SpeedAlertSeverity.MAJOR -> "Exceso de velocidad grave"
        SpeedAlertSeverity.NONE -> ""
    }
}