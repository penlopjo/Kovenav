package es.penlopjo.kovenav.core

import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * Todo T1.5: **cálculo solar puro** — ¿el sol está sobre el horizonte en una posición y una hora?
 * De ahí sale el **modo noche automático**: `AUTO` pinta de noche cuando el sol está bajo el
 * horizonte, `DÍA`/`NOCHE` fijan la paleta. Todo lo de este fichero es **puro** (sin Android) para
 * que la prueba JVM camine el cálculo con fechas y coordenadas conocidas (`SunTimesTest`),
 * incluidos los **casos polares** (sol de medianoche y noche polar) sin lanzar error.
 *
 * El algoritmo es el estándar de posición solar (NOAA/Wikipedia): anomalía media y longitud eclíptica
 * → declinación y ascensión recta; tiempo sidéreo local + longitud → ángulo horario; y la elevación
 * sale de la fórmula astronómica. La elevación **siempre** devuelve un valor en [-90, 90]: en los
 * polos y en los círculos polares el sol puede no ponerse (medianoche → día) o no salir (noche
 * polar), y la fórmula lo resuelve sola, sin casos especiales que fallen.
 */
object SunTimes {

    /** El horizonte con refracción: el sol se considera «arriba» cuando su disco toca el horizonte
     *  (-0.833°, la refracción atmosférica más el semidiámetro solar). */
    private const val HORIZON_DEG = -0.833

    /** Oblicuidad de la eclíptica, en grados. */
    private const val OBLIQUITY_DEG = 23.439

    /**
     * ¿El sol está sobre el horizonte en esta posición y momento? Los casos polares nunca fallan:
     * sol de medianoche → `true`, noche polar → `false`.
     */
    fun isDay(latDeg: Double, lngDeg: Double, timeMs: Long): Boolean =
        solarElevationDeg(latDeg, lngDeg, timeMs) > HORIZON_DEG

    /**
     * La elevación del sol, en grados sobre el horizonte. Algoritmo estándar (NOAA): siempre
     * devuelve un valor; no hay «sin dato».
     *
     * [latDeg] latitud (norte positivo), [lngDeg] longitud (este positivo), [timeMs] epoch millis.
     */
    fun solarElevationDeg(latDeg: Double, lngDeg: Double, timeMs: Long): Double {
        // Días desde J2000.0 (la época del algoritmo).
        val d = timeMs / 86_400_000.0 + 2440587.5 - 2451545.0
        // Anomalía media y longitud media (grados), normalizadas a [0, 360).
        val g = norm360(357.5291 + 0.98560028 * d)
        val meanLng = norm360(280.459 + 0.98564736 * d)
        // Ecuación del centro y longitud eclíptica de la Tierra vista desde el Sol.
        val gr = Math.toRadians(g)
        val center = 1.915 * sin(gr) + 0.020 * sin(2 * gr)
        val lambda = Math.toRadians(meanLng + center)
        // Declinación y ascensión recta (radianes) a partir de la longitud eclíptica.
        val eps = Math.toRadians(OBLIQUITY_DEG)
        val decl = asin(sin(eps) * sin(lambda))
        val ra = atan2(cos(eps) * sin(lambda), cos(lambda))
        // Tiempo sidéreo medio de Greenwich y ángulo horario (LST = GMST + longitud este).
        val gmst = norm360(280.46061837 + 360.98564736629 * d)
        val hourAngle = Math.toRadians(gmst + lngDeg) - ra
        // Elevación: sin(elev) = sin(lat)sin(decl) + cos(lat)cos(decl)cos(H).
        val lat = Math.toRadians(latDeg)
        val sinElev = sin(lat) * sin(decl) + cos(lat) * cos(decl) * cos(hourAngle)
        return Math.toDegrees(asin(sinElev.coerceIn(-1.0, 1.0)))
    }

    /** Normaliza un ángulo en grados a [0, 360) (`%` de Kotlin deja negativos). */
    private fun norm360(deg: Double): Double = ((deg % 360.0) + 360.0) % 360.0
}

/**
 * El **modo de la paleta** que elige el rider (Todo T1.5): `DÍA` y `NOCHE` fijan la paleta;
 * `AUTO` la sigue al sol ([SunTimes.isDay]). Se persiste; [KoveState.nightMode] sigue siendo el
 * **valor efectivo** que leen el mapa y la TFT (norma dura 3: una mesa, dos superficies).
 */
enum class NightPreference { DIA, NOCHE, AUTO }

/**
 * La regla **pura** del modo efectivo: dado el modo elegido y si es de día, ¿pinta de noche?
 *
 * - `DÍA` → nunca de noche;
 * - `NOCHE` → siempre de noche;
 * - `AUTO` → de noche cuando el sol **no** está (`!isDay`).
 */
fun effectiveNight(pref: NightPreference, isDay: Boolean): Boolean = when (pref) {
    NightPreference.DIA -> false
    NightPreference.NOCHE -> true
    NightPreference.AUTO -> !isDay
}

/**
 * La regla **pura** del ciclo del control `🌙` (Todo T1.5): cada pulsación avanza
 * `DÍA → NOCHE → AUTO → DÍA`. Misma clave, tres estados (la norma del rider: el control no
 * crece, cicla).
 */
fun nextNightPreference(pref: NightPreference): NightPreference = when (pref) {
    NightPreference.DIA -> NightPreference.NOCHE
    NightPreference.NOCHE -> NightPreference.AUTO
    NightPreference.AUTO -> NightPreference.DIA
}

/**
 * La palabra del modo, en las palabras que lee el rider (norma dura 3: una mesa, dos superficies —
 * la pintan el `🌙` del panel de móvil y el chip `🌙` de la TFT, y la nombran sus líneas de log).
 */
fun nightPreferenceLabel(pref: NightPreference): String = when (pref) {
    NightPreference.DIA -> "Día"
    NightPreference.NOCHE -> "Noche"
    NightPreference.AUTO -> "Auto"
}
