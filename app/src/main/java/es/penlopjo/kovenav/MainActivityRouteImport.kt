package es.penlopjo.kovenav

import androidx.activity.result.contract.ActivityResultContracts
import es.penlopjo.kovenav.core.GpxKml
import es.penlopjo.kovenav.core.KoveRuntime
import es.penlopjo.kovenav.core.RouteStore

/** Importing a touring route: the picker returns a content uri (GPX / KML). */
internal fun MainActivity.registerRouteImport() =
    registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val next = GpxKml.importToRoute(this, uri, KoveRuntime.route.value)
            KoveRuntime.route.value = next
            RouteStore.save(this, next)
        }
    }
