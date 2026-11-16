package es.penlopjo.kovenav

import android.app.Application
import android.widget.Toast
import androidx.preference.PreferenceManager
import com.google.android.libraries.places.api.Places
import es.penlopjo.kovenav.core.CameraMirror
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveRuntime
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.MapCentre
import es.penlopjo.kovenav.core.RadarStore
import es.penlopjo.kovenav.core.RadarWatch
import es.penlopjo.kovenav.kove.RemoteControlManager
import es.penlopjo.kovenav.nav.NavCoordinator
import es.penlopjo.kovenav.ui.PlacesSearch

/**
 * Creates the shared singletons: the logging sinks (UI, logcat and the rotating
 * file), the Navigation SDK controller (API key, navigator, guidance, TBT feed), the
 * Places API (New) client used for destination search, and the radar watch (the OSM
 * census loaded from the APK, the TTS voice, the buzz) with its daily Overpass refresh, and the
 * toast door of the handlebar remote (the mode switch of `● long` is announced on the press, see
 * `RemoteControlManager.switchMode`).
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
        // The toast door of the remote: `● long` is the only door that changes the mode, so the
        // line is read at the press. It is not announced from the UI: the mode is the default at
        // launch, and `RemoteUiScreen` re-composes on the main screen, the map screen and the
        // panel, so a toast on composition jumped at launch and at every screen change with a
        // mode the rider was already in.
        RemoteControlManager.toast = { text ->
            Toast.makeText(applicationContext, text, Toast.LENGTH_SHORT).show()
        }
        // El mando con guantes: `●` en modo paneo añade el centro de la cámara que manda el mapa.
        // El manager es un singleton sin contexto, así que la puerta se instala aquí, sobre el
        // contexto de la app, y la instantánea leída es la cámara del dueño del mapa
        // ([CameraMirror.phoneOwns]), el mismo dueño que [HandlebarKeyManager] desplaza.
        RemoteControlManager.addCentre = {
            val s = if (CameraMirror.phoneOwns()) CameraMirror.phoneCam.value else CameraMirror.panelCam.value
            MapCentre.addCentre(applicationContext, s, "el mando QXS-001")
        }
        NavCoordinator(this)
        // The radar census ships in the APK, so it is read on launch (the first corridor
        // search must not wait for a file), and Overpass refreshes it in background,
        // once a day, on the wifi the phone has at launch — never on the ride.
        RadarStore.init(this)
        RadarWatch.init(this)
        RadarStore.refreshDaily(this)
        KoveState.radarWatchOn.value = PreferenceManager.getDefaultSharedPreferences(this)
            .getBoolean(MainActivity.KEY_RADAR_WATCH, true)
        KoveLog.add("radar", "vigilancia de radares ${if (KoveState.radarWatchOn.value) "on" else "off"}")
    }
}
