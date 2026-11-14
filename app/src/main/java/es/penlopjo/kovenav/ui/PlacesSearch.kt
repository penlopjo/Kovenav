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
import com.google.android.libraries.places.api.model.RectangularBounds
import com.google.android.libraries.places.api.net.FetchPlaceRequest
import com.google.android.libraries.places.api.net.SearchNearbyRequest
import es.penlopjo.kovenav.core.KoveLog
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
    "gas_station" to "Gasolinero",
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
 * for a bike stop without typing anything: that is the Google Maps "Gasolinero /
 * Parada" row, and it is the fastest way to add a stop with gloves on.
 */
class PlacesSearch(context: Context) {

    private val client: PlacesClient = Places.createClient(context)
    private var token = AutocompleteSessionToken.newInstance()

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
     * Places API (New) **`SearchNearby`** inside [box], ranked by distance: this is the
     * billable request behind the POIs of the route, so it runs **on a category tick**
     * and once per tick, never on a timer. The Cloud console must have *Search Nearby*
     * enabled for the Places API (New) key, or the log records the refusal.
     */
    fun nearby(type: Place.Type, box: RectangularBounds, cb: (List<NearbyPoi>) -> Unit) {
        // `SearchNearbyRequest.builder` takes the two **required** fields (the box and
        // the fields the rows carry); the rest of the builder calls are optional.
        val request = SearchNearbyRequest
            .builder(box, listOf(Place.Field.ID, Place.Field.NAME, Place.Field.LOCATION))
            // `setIncludedPrimaryTypes` takes the REST type **names**, not the enum: in
            // lowercase, as Places API (New) spells them (`gas_station`).
            .setIncludedPrimaryTypes(listOf(type.name.lowercase()))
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
                KoveLog.add("places", "SearchNearby '$type' falló: ${e.message}")
                cb(emptyList())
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
            "Gasolinero" to "gasolinera",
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
    }
}
