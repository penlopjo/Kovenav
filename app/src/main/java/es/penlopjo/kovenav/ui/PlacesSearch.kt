package es.penlopjo.kovenav.ui

import android.content.Context
import com.google.android.gms.maps.model.LatLng
import com.google.android.libraries.places.api.Places
import com.google.android.libraries.places.api.model.AutocompleteSessionToken
import com.google.android.libraries.places.api.model.kotlin.circularBounds
import com.google.android.libraries.places.api.net.kotlin.findAutocompletePredictionsRequest
import com.google.android.libraries.places.api.net.PlacesClient
import com.google.android.libraries.places.api.model.Place
import com.google.android.libraries.places.api.net.FetchPlaceRequest
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.RouteStore

/** A place coming from the autocomplete, ready to become a waypoint. */
data class Prediction(
    val placeId: String,
    val primary: String,
    val secondary: String,
)

/**
 * Places API (New) autocomplete used to pick destinations. A session token keeps
 * the billing model correct (autocomplete + route counts as one session) and
 * results are biased around the rider so nearby places come first.
 */
class PlacesSearch(context: Context) {

    private val client: PlacesClient = Places.createClient(context)
    private var token = AutocompleteSessionToken.newInstance()

    fun predictions(text: String, around: LatLng?, callback: (List<Prediction>) -> Unit) {
        if (text.isBlank()) {
            callback(emptyList())
            return
        }
        val request = findAutocompletePredictionsRequest {
            setQuery(text.trim())
            setSessionToken(token)
            if (around != null) setLocationBias(circularBounds(around, 50_000.0))
        }
        client.findAutocompletePredictions(request)
            .addOnSuccessListener { response ->
                callback(
                    response.autocompletePredictions.map {
                        Prediction(
                            placeId = it.placeId,
                            primary = it.getPrimaryText(null).toString(),
                            secondary = it.getSecondaryText(null).toString(),
                        )
                    },
                )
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

}
