package es.penlopjo.kovenav

import androidx.activity.result.contract.ActivityResultContracts
import es.penlopjo.kovenav.core.GpxKml
import es.penlopjo.kovenav.core.RouteOps

/** Importing a touring route: the picker returns a content uri (GPX / KML). The file is read
 *  into stops and the **door** writes the card (hard rule 6, Todo T1.1): before, this door
 *  wrote `KoveRuntime.route` and saved directly, the silent writer [RouteOps] was made to
 *  end. [GpxKml.importStops] only reads; `RouteOps.appendStops` adds the stops to the card
 *  (deduplicating the ones already there) and logs who wrote it. */
internal fun MainActivity.registerRouteImport() =
    registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val stops = GpxKml.importStops(this, uri)
            if (stops.isNotEmpty()) RouteOps.appendStops(this, stops, "la importación")
        }
    }