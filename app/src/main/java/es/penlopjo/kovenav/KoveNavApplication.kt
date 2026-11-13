package es.penlopjo.kovenav

import android.app.Application
import com.google.android.libraries.places.api.Places
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveRuntime
import es.penlopjo.kovenav.nav.NavCoordinator
import es.penlopjo.kovenav.ui.PlacesSearch

/**
 * Creates the shared singletons: the logging sinks (UI, logcat and the rotating
 * file), the Navigation SDK controller (API key, navigator, guidance, TBT feed) and
 * the Places API (New) client used for destination search.
 */
class KoveNavApplication : Application() {

    override fun onCreate() {
        super.onCreate()
        // First thing: enable the file + logcat sinks so every later line is recorded
        // even if the app crashes minutes afterwards.
        KoveLog.init(this)
        // Any uncaught exception must be recorded before the process dies: that is
        // the only way to see failures in the field, with no PC.
        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            KoveLog.logCrash(t, e)
            previousHandler?.uncaughtException(t, e)
        }
        val key = BuildConfig.MAPS_API_KEY
        KoveLog.add("app", "KoveNav starting (API key " + (if (key.isNotBlank()) "loaded" else "MISSING") + ")")
        Places.initializeWithNewPlacesApiEnabled(applicationContext, key)
        KoveRuntime.search = PlacesSearch(applicationContext)
        NavCoordinator(this)
    }
}
