package es.penlopjo.kovenav.core

/**
 * Perfil de altitud (Todo T3.1): la regla **pura** del perfil de la ruta — los puntos de la
 * gráfica (kilómetro acumulado + altitud en metros), el remontante y el descendente con umbral de
 * ruido, y la reducción a lo que la gráfica de un teléfono puede dibujar. El pegamento Android
 * (de dónde salen las alturas: el `<ele>` del GPX importado o el Valhalla `/height`, y la
 * invalidación al cambiar la ruta) vive fuera de este fichero y **no se testea en JVM**
 * (precedente: [MaintenanceWatcher]/[TripWatcher]); esto sí, como [CurveAhead] y [Telemetry].
 *
 * Dos reglas del roadmap que viven aquí y no en un layout (norma dura 3):
 *
 * 1. **Máximo 200 puntos de gráfica**: más puntos no dan detalle en una pantalla de teléfono,
 *    dan ruido; [downsample] deja como mucho [MAX_POINTS] y **siempre** el primero y el último
 *    (los extremos de la ruta se ven siempre).
 * 2. **Desnivel con umbral de ruido de 10 m**: un cambio de altitud menor que [NOISE_M] no cuenta
 *    como subida ni bajada (el ancla sólo se mueve cuando la altitud se ha movido lo suficiente),
 *    así las ondulaciones pequeñas del GPS o de un puente no acumulan desnivel espurio.
 *
 * El desnivel se calcula sobre la serie **completa** (el umbral filtra ahí) y la gráfica lleva los
 * puntos reducidos: el número del rider y la gráfica no se contaminan el uno al otro.
 */
object ElevationProfile {

    /** Máximo de puntos de la gráfica (Todo T3.1). */
    const val MAX_POINTS = 200

    /** Umbral de ruido del desnivel, en metros (Todo T3.1): se ajusta en campo ([campo]). */
    const val NOISE_M = 10.0

    /** Un punto de la gráfica: kilómetro acumulado a lo largo de la ruta y altitud en metros. */
    data class Sample(val km: Double, val meters: Double)

    /** El contexto que el rider pidió el 2026-12-26: una parada del perfil con su nombre y la
     *  altitud en la que cae sobre la carretera — «en qué altura está cada elemento». */
    data class Mark(val label: String, val km: Double, val meters: Double)

    /** El perfil: los puntos de la gráfica (≤ [MAX_POINTS]) y el remontante/descendente en
     *  metros, calculados sobre la serie completa con el umbral de ruido. [marks] lleva la altura
     *  de cada parada proyectada sobre la forma del perfil (vacío hasta que el watcher los una). */
    data class Profile(
        val samples: List<Sample>,
        val ascentM: Double,
        val descentM: Double,
        val marks: List<Mark> = emptyList(),
    )

    /** Dónde cae un punto sobre la carretera del perfil: el km acumulado de su proyección y la
     *  altitud interpolada entre las muestras vecinas (la parada no tiene altura propia: la tiene
     *  la carretera por la que pasa). `null` si la forma o las muestras no cuadran. */
    fun projectOnto(
        shape: List<Pair<Double, Double>>,
        samples: List<Sample>,
        at: Pair<Double, Double>,
    ): Pair<Double, Double>? {
        if (shape.size < 2 || samples.size != shape.size) return null
        val latK = 111.32
        var bestD = Double.MAX_VALUE
        var bestKm = 0.0
        var bestM = 0.0
        for (i in 1 until shape.size) {
            val a = shape[i - 1]
            val b = shape[i]
            val cosM = Math.cos(Math.toRadians((a.first + b.first) / 2))
            val dx = (b.first - a.first) * latK
            val dy = (b.second - a.second) * latK * cosM
            val len2 = dx * dx + dy * dy
            val t = if (len2 <= 1e-12) 0.0 else
                (((at.first - a.first) * latK * dx + (at.second - a.second) * latK * cosM * dy) / len2)
                .coerceIn(0.0, 1.0)
            val qx = a.first + t * (b.first - a.first)
            val qy = a.second + t * (b.second - a.second)
            val d = Math.sqrt(
                (at.first - qx) * (at.first - qx) * latK * latK +
                    (at.second - qy) * (at.second - qy) * latK * latK * cosM * cosM,
            )
            if (d < bestD) {
                bestD = d
                bestKm = samples[i - 1].km + t * (samples[i].km - samples[i - 1].km)
                bestM = samples[i - 1].meters + t * (samples[i].meters - samples[i - 1].meters)
            }
        }
        return bestKm to bestM
    }

    /** Kilómetros acumulados a lo largo de la forma: [RoadPois.km] entre puntos consecutivos, el
     *  primero a 0. La geometría es la de la app, no una inventada (norma del roadmap). */
    fun cumulativeKms(coords: List<Pair<Double, Double>>): List<Double> {
        val out = ArrayList<Double>(coords.size)
        var acc = 0.0
        for (i in coords.indices) {
            if (i > 0) acc += RoadPois.km(coords[i - 1], coords[i])
            out.add(acc)
        }
        return out
    }

    /** Reduce a como mucho [MAX_POINTS] puntos **conservando el primero y el último** (índices
     *  uniformes con el último forzado): la gráfica no crece con las paradas y los extremos de la
     *  ruta se ven siempre. */
    fun downsample(samples: List<Sample>): List<Sample> {
        if (samples.size <= MAX_POINTS) return samples
        val lastIndex = samples.lastIndex
        val out = ArrayList<Sample>(MAX_POINTS)
        for (k in 0 until MAX_POINTS) {
            val idx = if (k == MAX_POINTS - 1) lastIndex
            else (k.toLong() * lastIndex / (MAX_POINTS - 1)).toInt()
            out.add(samples[idx])
        }
        return out
    }

    /** Muestrea la forma a como mucho [max] puntos conservando el primero y el último: el perfil
     *  se pide al servidor sobre la forma de la **ruta** (el polyline del SDK), no parada por
     *  parada (pedida del rider 2026-12-26: «el perfil debería hacerse con la ruta seleccionada…
     *  un único elemento (son 200 km) y no me muestra el perfil»). */
    fun sampleCoords(coords: List<Pair<Double, Double>>, max: Int): List<Pair<Double, Double>> {
        if (coords.size <= max) return coords
        val lastIndex = coords.lastIndex
        val out = ArrayList<Pair<Double, Double>>(max)
        for (k in 0 until max) {
            val idx = if (k == max - 1) lastIndex
            else (k.toLong() * lastIndex / (max - 1)).toInt()
            out.add(coords[idx])
        }
        return out
    }

    /** Remontante y descendente en metros con el umbral de ruido [NOISE_M]: el ancla sólo se
     *  mueve cuando la altitud se ha movido al menos [NOISE_M] respecto a él, así las ondulaciones
     *  pequeñas no acumulan desnivel espurio. Sin muestras, (0, 0). */
    fun ascentDescent(samples: List<Sample>): Pair<Double, Double> {
        var anchor = samples.firstOrNull()?.meters ?: return 0.0 to 0.0
        var ascent = 0.0
        var descent = 0.0
        for (s in samples.drop(1)) {
            val d = s.meters - anchor
            when {
                d >= NOISE_M -> {
                    ascent += d
                    anchor = s.meters
                }
                d <= -NOISE_M -> {
                    descent += -d
                    anchor = s.meters
                }
            }
        }
        return ascent to descent
    }

    /** Construye el perfil a partir de las coordenadas de las paradas y sus alturas (metros, una
     *  por coordenada, en el mismo orden). `null` si la forma tiene menos de dos puntos, si no
     *  hay alturas o si el número de alturas no casa con el de coordenadas — la regla **no
     *  inventa datos**: quien llama (el `<ele>` del GPX o el Valhalla `/height`) decide qué hacer
     *  con el `null` y lo dice en el log. */
    fun of(coords: List<Pair<Double, Double>>, heights: List<Double>?): Profile? {
        if (coords.size < 2) return null
        val h = heights ?: return null
        if (h.size != coords.size) return null
        val kms = cumulativeKms(coords)
        val samples = kms.mapIndexed { i, km -> Sample(km, h[i]) }
        val (ascent, descent) = ascentDescent(samples)
        return Profile(downsample(samples), ascent, descent)
    }
}