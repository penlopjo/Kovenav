package es.penlopjo.kovenav.ui

import android.content.Context
import android.graphics.Bitmap
import com.google.android.gms.maps.model.LatLng
import com.google.android.libraries.places.api.Places
import com.google.android.libraries.places.api.model.AutocompleteSessionToken
import com.google.android.libraries.places.api.model.kotlin.circularBounds
import com.google.android.libraries.places.api.net.kotlin.findAutocompletePredictionsRequest
import com.google.android.libraries.places.api.net.kotlin.fetchPhotoRequest
import com.google.android.libraries.places.api.net.PlacesClient
import com.google.android.libraries.places.api.model.Place
import com.google.android.libraries.places.api.model.TypeFilter
import com.google.android.libraries.places.api.net.FetchPlaceRequest
import com.google.android.libraries.places.api.net.SearchNearbyRequest
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.RouteStore

/**
 * A place coming from the autocomplete, ready to become a waypoint.
 *
 * [distanceMeters] and [types] come from the autocomplete itself
 * (`getDistanceMeters` needs `setOrigin`, `getTypes` gives the place category), so
 * the result rows show what Google Maps shows: name, address, category and how far
 * it is. They are not persisted in [RouteStore] (the saved route keeps the place id,
 * name and coordinates), and default to "unknown" after a process kill.
 *
 * A waypoint added by **long-press on the map** (the Google Maps drop-a-pin) has no
 * Places place id, so its [placeId] is the synthetic `coord:lat,lng` key and
 * [isManualPin] tells the navigation that the coordinates are the origin of the stop.
 */
data class Prediction(
    val placeId: String,
    val primary: String,
    val secondary: String,
    val distanceMeters: Int = -1,
    val types: List<String> = emptyList(),
    /** Altitud en metros que traía el GPX importado (`<ele>`, Todo T3.1); `null` si no la traía
     *  (el perfil de altitud llamará entonces a Valhalla `/height`). Los resultados de Places no
     *  la traen. */
    val ele: Double? = null,
)

/** Google Maps shows the category of every result: map the Places types to a label. */
fun Prediction.categoryLabel(): String {
    types.forEach { t -> CATEGORY_LABELS[t]?.let { return it } }
    return ""
}

/** The synthetic place id of a pin dropped on the map (`coord:lat,lng`). */
fun Prediction.isManualPin(): Boolean = placeId.startsWith("coord:")

/** Coordinates of a map-dropped pin; null for a Places place id. */
fun Prediction.coordPin(): LatLng? {
    if (!isManualPin()) return null
    val parts = placeId.removePrefix("coord:").split(",")
    if (parts.size != 2) return null
    val lat = parts[0].toDoubleOrNull() ?: return null
    val lng = parts[1].toDoubleOrNull() ?: return null
    return LatLng(lat, lng)
}

/** "4,2 km" / "380 m", Google Maps style; empty when the distance is unknown. */
fun Prediction.distanceLabel(): String = when {
    distanceMeters < 0 -> ""
    distanceMeters < 950 -> "$distanceMeters m"
    else -> "%.1f km".format(distanceMeters / 1000.0)
}

private val CATEGORY_LABELS = mapOf(
    "gas_station" to "Gasolinera",
    "car_repair" to "Taller",
    "bicycle_store" to "Taller",
    "restaurant" to "Comida",
    "cafe" to "Café",
    "bar" to "Bar",
    "food" to "Comida",
    "lodging" to "Hotel",
    "supermarket" to "Super",
    "convenience_store" to "Tienda",
    "store" to "Tienda",
    "park" to "Parada",
    "point_of_interest" to "Lugar",
    "pharmacy" to "Farmacia",
    "hospital" to "Hospital",
    "atm" to "Banco",
    "bank" to "Banco",
    "parking" to "Parking",
    "auto_rental" to "Alquiler",
    "electric_vehicle_charging_station" to "Cargador",
    "street" to "Calle",
    "route" to "Carretera",
    "premise" to "Dirección",
    "establishment" to "Lugar",
)

/**
 * The Google Maps place card data, fetched on an explicit press on a result: rating,
 * address, open/closed, and the place's own photo (the SDK returns the bitmap, so no
 * image library is needed). Place Details **and** Place Photo are billable, so this
 * never runs on the whole autocomplete list, only on the result the rider pressed.
 *
 * [photoCredit] is the **required** Places attribution of the photo
 * (`PhotoMetadata.getAttributions()`, an HTML string): the Places API Terms oblige
 * showing the photo's attribution next to the photo, so the photo is never shown
 * without it. The HTML tags are stripped for the row; the links are not clickable.
 */
data class PlaceCard(
    val rating: String = "sin valoración",
    val address: String = "",
    val status: String = "",
    val photo: Bitmap? = null,
    val photoCredit: String = "",
)

/** The Places attributions are HTML; the row shows the text, not the links. */
private fun cleanAttribution(html: String): String =
    html.replace(Regex("<[^>]*>"), " ").replace(Regex("\\s+"), " ").trim()

/**
 * Places API (New) autocomplete used to pick destinations. A session token keeps
 * the billing model correct (autocomplete + route counts as one session) and results
 * are biased around the rider so nearby places come first.
 *
 * The rider types the destination, and the [QUICK_CHIPS] row sets a category query
 * for a bike stop without typing anything: that is the Google Maps "Gasolinera /
 * Parada" row, and it is the fastest way to add a stop with gloves on.
 */
class PlacesSearch(context: Context) {

    private val client: PlacesClient = Places.createClient(context)
    private var token = AutocompleteSessionToken.newInstance()
    private var dnsWarned = false

    /** The bike hotspot is a network with **no internet**: it carries the map to the TFT, and inside
     *  it the Places SDK cannot resolve `places.googleapis.com`. The field log measured the damage in
     *  the rider's terms: seven `Unable to resolve host` lines while they typed, each answered with
     *  `0 más cercanos`, so the pill looked broken. The first DNS failure of a session says what is
     *  missing in words the rider can act on: a search needs the phone's own data (mobile data or a
     *  WiFi with internet), the bike network only moves the map. */
    private fun dnsNote(msg: String) {
        if (!msg.contains("Unable to resolve host")) return
        if (dnsWarned) return
        dnsWarned = true
        KoveLog.add(
            "places",
            "búsqueda sin internet: el teléfono está en ${KoveState.ssid.value} (ip ${KoveState.wifiIp.value}), " +
                "que es la red de la moto y no da salida a Google. La píldora y los chips de lugares " +
                "necesitan datos en el teléfono (datos móviles o un WiFi con internet); la TFT sólo " +
                "recibe el mapa, así que buscar desde el manillar exige tener datos. Los 0 resultados " +
                "de esta sesión no son un fallo de la app.",
        )
    }

    /**
     * Autocomplete for [text]. [around] biases the results to 50 km around the rider
     * **and** is passed as origin, which is what makes `getDistanceMeters` come back.
     * `establishmentsOnly` restricts to businesses (the quick chips), so a chip never
     * returns a bare street name.
     */
    fun predictions(
        text: String,
        around: LatLng?,
        callback: (List<Prediction>) -> Unit,
        establishmentsOnly: Boolean = false,
    ) {
        if (text.isBlank()) {
            callback(emptyList())
            return
        }
        val request = findAutocompletePredictionsRequest {
            setQuery(text.trim())
            setSessionToken(token)
            if (around != null) {
                setLocationBias(circularBounds(around, 50_000.0))
                setOrigin(around)
            }
            if (establishmentsOnly) setTypeFilter(TypeFilter.ESTABLISHMENT)
        }
        // One line per request: with no line the field log cannot tell whether the UI
        // asked for a search at all (a pill that seems dead is this question).
        KoveLog.add("places", "autocomplete '$text' (establecimientos=${establishmentsOnly})")
        client.findAutocompletePredictions(request)
            .addOnSuccessListener { response ->
                // Ordered by the distance **to the rider**, closest first: Places answers
                // autocomplete by relevance to the text, so a chip query for `gasolinera`
                // puts a 168 km station above a 54 km one, and the rider picks what is on
                // the way. `distanceMeters` comes back because `setOrigin` was set; a
                // result without a distance (no fix, or a place outside the bias) goes
                // last, so a list never starts with an unknown.
                val preds =
                    response.autocompletePredictions
                        .map {
                            Prediction(
                                placeId = it.placeId,
                                primary = it.getPrimaryText(null).toString(),
                                secondary = it.getSecondaryText(null).toString(),
                                distanceMeters = it.distanceMeters ?: -1,
                                types = it.types,
                            )
                        }
                        .sortedWith(
                            compareBy { if (it.distanceMeters < 0) Int.MAX_VALUE else it.distanceMeters },
                        )
                KoveLog.add("places", "autocomplete '$text' → ${preds.size} resultado(s)")
                callback(preds)
            }
            .addOnFailureListener { e ->
                KoveLog.add("places", "Autocomplete failed: ${e.message}")
                dnsNote(e.message ?: "")
                callback(emptyList())
            }
    }

    /** A new token starts a fresh billing session for a new set of queries. */
    fun resetSession() {
        token = AutocompleteSessionToken.newInstance()
    }

    /**
     * The autocomplete gives place ids, not coordinates, so the GPX export needs this
     * `FetchPlace` call for each waypoint. Coordinates are cached in [RouteStore] and
     * the callback fires only when a new one arrives.
     */
    fun placeCoord(placeId: String, onCoord: (Double, Double) -> Unit = { _, _ -> }) {
        if (placeId.isBlank()) return
        val request = FetchPlaceRequest.newInstance(placeId, listOf(Place.Field.ID, Place.Field.LOCATION))
        client.fetchPlace(request)
            .addOnSuccessListener { response ->
                val latLng = response.place.latLng ?: return@addOnSuccessListener
                RouteStore.rememberCoord(placeId, latLng.latitude, latLng.longitude)
                onCoord(latLng.latitude, latLng.longitude)
            }
            .addOnFailureListener { e ->
                KoveLog.add("places", "FetchPlace falló '$placeId': ${e.message}")
            }
    }

    /** A POI row from `SearchNearby`: id, name and location are all the card needs. */
    data class NearbyPoi(val id: String, val name: String, val lat: Double, val lng: Double)

    /**
     * Places API (New) **`SearchNearby`** in a **circle** around [center], ranked by
     * distance: this is the billable request behind the POIs of the route and behind the
     * quick chips, so it runs **on a tick** and once per tick, never on a timer.
     *
     * The bias has to be a circle: `RankPreference.DISTANCE` is only available for a
     * circular bias, and with a rectangle the API falls back to prominence, so the answer
     * is the set of most famous places of the region, not the closest. The rider that
     * asks for `gasolinera` at 2.7 km gets the 20 closest to the point they are on, in
     * that order, which is the Google Maps behaviour.
     *
     * [restType] is the REST type **name** in lowercase (`gas_station`), not the enum
     * spelling; the console must have *Search Nearby* enabled for the Places API (New)
     * key, or the log records the refusal.
     */
    fun nearby(restType: String, center: Pair<Double, Double>, radiusKm: Double, cb: (List<NearbyPoi>) -> Unit) {
        val request = SearchNearbyRequest
            .builder(
                // `circularBounds` is a `LocationRestriction`, so the circle is the bias.
                circularBounds(LatLng(center.first, center.second), radiusKm * 1000.0),
                // Fields **Basic** (`ID`, `NAME`, `LOCATION`): the list needs these three
                // and nothing more, so the request stays in the cheapest tier. Adding
                // `FORMATTED_ADDRESS` here would move every POI search to Fields Advanced.
                listOf(Place.Field.ID, Place.Field.NAME, Place.Field.LOCATION),
            )
            .setIncludedPrimaryTypes(listOf(restType))
            .setRankPreference(SearchNearbyRequest.RankPreference.DISTANCE)
            .setMaxResultCount(20)
            .build()
        client.searchNearby(request)
            .addOnSuccessListener { res ->
                cb(
                    res.places.mapNotNull { p ->
                        val ll = p.latLng ?: return@mapNotNull null
                        NearbyPoi(p.id, p.name ?: "", ll.latitude, ll.longitude)
                    },
                )
            }
            .addOnFailureListener { e ->
                KoveLog.add("places", "SearchNearby '$restType' falló: ${e.message}")
                dnsNote(e.message ?: "")
                cb(emptyList())
            }
    }

    /**
     * A quick chip press: the **closest** places of the chip category, in distance order.
     *
     * A chip is a category, not a text to match, so it goes through `SearchNearby` and
     * not through autocomplete: autocomplete answers by **relevance to the text** and
     * returns ~10 predictions, so the station 2.7 km away is not in the answer when the
     * region has 40 prominent ones, and sorting what came back by distance cannot put
     * the missing one first. With `SearchNearby` the closest 20 come back already
     * ordered, and the rider picks what is on the way.
     *
     * A chip text Places has no type for (`área de descanso`) falls back to the
     * autocomplete, establishments only.
     */
    fun chipSearch(text: String, center: LatLng?, cb: (List<Prediction>) -> Unit) {
        val rest = CHIP_TYPES[text.trim().lowercase()]
        if (rest == null || center == null) {
            predictions(text, center, cb, establishmentsOnly = true)
            return
        }
        KoveLog.add("places", "chip '$text' → SearchNearby '$rest' · ${CHIP_RADIUS_KM} km a mí")
        nearby(rest, center.latitude to center.longitude, CHIP_RADIUS_KM) { raw ->
            val preds = raw.map { p ->
                Prediction(
                    placeId = p.id,
                    primary = p.name,
                    secondary = "",
                    distanceMeters = (straightKm(center.latitude, center.longitude, p.lat, p.lng) * 1000).toInt(),
                    // The REST type name is the key of `CATEGORY_LABELS`, so the row shows
                    // `Gasolinera` like Google Maps does.
                    types = listOf(rest),
                )
            }.sortedBy { it.distanceMeters }
            KoveLog.add("places", "chip '$text' → ${preds.size} más cercanos")
            cb(preds)
        }
    }

    /**
     * One `FetchPlace` with the fields the Google Maps place card shows (rating,
     * formatted address, open/closed, photo metadata), then one `FetchPhoto` for the
     * first photo. Billable, so it is called on an explicit tap on a result, never on
     * the autocomplete list.
     */
    fun placeDetail(placeId: String, onCard: (PlaceCard) -> Unit) {
        if (placeId.isBlank()) return
        val request = FetchPlaceRequest.newInstance(
            placeId,
            listOf(
                Place.Field.ID,
                Place.Field.NAME,
                Place.Field.ADDRESS,
                Place.Field.RATING,
                Place.Field.BUSINESS_STATUS,
                Place.Field.PHOTO_METADATAS,
            ),
        )
        client.fetchPlace(request)
            .addOnSuccessListener { response ->
                val p = response.place
                val card = PlaceCard(
                    rating = p.rating?.let { "%.1f ★".format(it) } ?: "sin valoración",
                    address = p.address ?: "",
                    status = p.businessStatus?.name?.lowercase() ?: "",
                )
                val meta = p.photoMetadatas?.firstOrNull()
                if (meta == null) {
                    onCard(card)
                    return@addOnSuccessListener
                }
                // 400 px wide: the row thumbnail of Google Maps, not the full photo.
                val credit = cleanAttribution(meta.attributions ?: "")
                client.fetchPhoto(fetchPhotoRequest(meta) { setMaxWidth(400) })
                    .addOnSuccessListener { resp ->
                        onCard(card.copy(photo = resp.bitmap, photoCredit = credit))
                    }
                    .addOnFailureListener { e ->
                        KoveLog.add("places", "FetchPhoto falló '$placeId': ${e.message}")
                        onCard(card)
                    }
            }
            .addOnFailureListener { e ->
                KoveLog.add("places", "FetchPlace detalles falló '$placeId': ${e.message}")
            }
    }

    companion object {
        /**
         * The bike-stop row under the search box: label → autocomplete query. The
         * queries are in Spanish because the rider dictates and types in Spanish
         * (`es-ES`), and Places matches the local language better.
         */
        val QUICK_CHIPS = listOf(
            "Gasolinera" to "gasolinera",
            "Taller" to "taller de motos",
            "Comida" to "restaurante",
            "Café" to "cafetería",
            "Super" to "supermercado",
            "Hotel" to "hotel",
            "Cargador" to "electric vehicle charging station",
            "Parada" to "área de descanso",
            "Farmacia" to "farmacia",
            "Parking" to "parking",
        )

        /**
         * Chip query → Places API (New) **primary type name** (lowercase), the form
         * `setIncludedPrimaryTypes` takes. `Place.Type` has no entry for
         * `electric_vehicle_charging_station`, so the map is keyed on the REST names, not
         * on the enum. `área de descanso` is deliberately absent: a rest area is not a
         * Places type, so that chip stays an autocomplete query.
         */
        val CHIP_TYPES = mapOf(
            "gasolinera" to "gas_station",
            "taller de motos" to "car_repair",
            "restaurante" to "restaurant",
            "cafetería" to "cafe",
            "supermercado" to "supermarket",
            "hotel" to "lodging",
            "electric vehicle charging station" to "electric_vehicle_charging_station",
            "farmacia" to "pharmacy",
            "parking" to "parking",
        )

        /** Radius of a chip search, in km: the rider on a bike reaches a 10 km detour. */
        const val CHIP_RADIUS_KM = 10.0
    }
}

/** Straight-line km (the same equirectangular form [RoadPois] uses). */
private fun straightKm(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
    val dLat = Math.toRadians(lat2 - lat1)
    val dLng = Math.toRadians(lng2 - lng1)
    val x = dLng * Math.cos(Math.toRadians((lat1 + lat2) / 2))
    return 6371.0 * Math.sqrt(dLat * dLat + x * x)
}
