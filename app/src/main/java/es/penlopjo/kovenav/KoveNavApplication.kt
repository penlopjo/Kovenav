package es.penlopjo.kovenav

import android.app.Activity
import android.app.Application
import android.content.Intent
import android.widget.Toast
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import com.google.android.libraries.places.api.Places
import es.penlopjo.kovenav.core.CurveWatcher
import es.penlopjo.kovenav.kove.QxsMediaBrowserService
import es.penlopjo.kovenav.core.ElevationWatcher
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveRuntime
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.MaintenanceStore
import es.penlopjo.kovenav.core.MaintenanceWatcher
import es.penlopjo.kovenav.core.MirrorFrame
import es.penlopjo.kovenav.core.RadarStore
import es.penlopjo.kovenav.core.RadarWatch
import es.penlopjo.kovenav.core.RangeWatcher
import es.penlopjo.kovenav.core.NightWatcher
import es.penlopjo.kovenav.core.TripWatcher
import es.penlopjo.kovenav.core.TrackWatcher
import es.penlopjo.kovenav.core.OsmSimWatcher
import es.penlopjo.kovenav.core.TrackGuideWatcher
import es.penlopjo.kovenav.core.AemetAlertWatcher
import es.penlopjo.kovenav.core.WaypointWatcher
import es.penlopjo.kovenav.core.OffroadWatcher
import es.penlopjo.kovenav.core.PoiWatcher
import es.penlopjo.kovenav.core.RideAlerter
import es.penlopjo.kovenav.core.RouteFamily
import es.penlopjo.kovenav.core.MapTrackStore
import es.penlopjo.kovenav.core.RouteLibraryStore
import es.penlopjo.kovenav.core.RoadbookStore
import es.penlopjo.kovenav.core.PdfStripStore
import es.penlopjo.kovenav.core.RoadbookWatcher
import es.penlopjo.kovenav.kove.BleAutoConnect
import es.penlopjo.kovenav.kove.RemoteControlManager
import es.penlopjo.kovenav.mirror.MirrorService
import es.penlopjo.kovenav.ride.SosSender
import es.penlopjo.kovenav.ride.SosService
import es.penlopjo.kovenav.nav.NavCoordinator
import es.penlopjo.kovenav.nav.OsmNav
import es.penlopjo.kovenav.nav.OsmRouter
import es.penlopjo.kovenav.nav.RideLocationSource
import es.penlopjo.kovenav.ui.PlacesSearch

/**
 * Creates the shared singletons: the logging sinks (UI, logcat and the rotating
 * file), the Navigation SDK controller (API key, navigator, guidance, TBT feed), the
 * Places API (New) client used for destination search, and the radar watch (the OSM
 * census loaded from the APK, the TTS voice, the buzz) with its daily Overpass refresh, and the
 * toast door of the handlebar remote (the mode switch of `● long` is announced on the press, see
 * `RemoteControlManager.switchMode`), and the mode door of that same remote (the mode is restored
 * from prefs at launch and written back at the press, see `RemoteControlManager.modePersist`).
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
        // La regla del rider (2026-12-30): cerrar la aplicación desde recientes termina la
        // navegación. `onTaskRemoved` no nos llega: `StepsDataService` está ligado al SDK y los
        // servicios ligados no reciben el callback; el banco lo midió. La señal visible de que la
        // tarea desaparece es la actividad destruida con `isFinishing`: home y pantalla apagada
        // sólo producen `onStop`, y un cambio de configuración también deja `isFinishing` en false.
        var closingFromRecents = false
        registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityCreated(a: Activity, s: android.os.Bundle?) = Unit
            // Una tarea nueva limpia la bandera: el cierre sólo se declara una vez por tarea.
            override fun onActivityStarted(a: Activity) {
                closingFromRecents = false
                AemetAlertWatcher.reopenForNewTask()
            }
            override fun onActivityResumed(a: Activity) = Unit
            override fun onActivityPaused(a: Activity) = Unit
            override fun onActivityStopped(a: Activity) = Unit
            override fun onActivitySaveInstanceState(a: Activity, s: android.os.Bundle) = Unit
            override fun onActivityDestroyed(a: Activity) {
                if (!a.isFinishing) return
                if (a !is MainActivity && a !is MapPreviewActivity) return
                if (closingFromRecents) return
                closingFromRecents = true
                KoveLog.add(
                    "svc",
                    "la aplicacion se cerro desde recientes: la navegacion termina y el pintado se para",
                )
                KoveRuntime.nav?.stopNavigation()
                KoveRuntime.stopMirror(this@KoveNavApplication)
                // Sin esto el proceso en caché queda con sus peticiones de GPS y los watchers
                // siguen anunciando curvas y rutas con la aplicación fuera de la pantalla
                // (rider 2026-12-30: «sigo escuchando avisos» tras cerrar).
                RideLocationSource.releaseAll(this@KoveNavApplication)
                // Parar la guía cambia la ruta y ese cambio disparaba el refresh de Aemet: el
                // aviso de nieblas se oía justo al cerrar (rider 2026-12-30).
                AemetAlertWatcher.muteForTaskRemoval()
                // El navegador de medios vive con la app: si no se para, el proceso queda
                // ligado a él y la app no sale de memoria tras el cierre (banco 2026-12-30).
                stopService(Intent(this@KoveNavApplication, QxsMediaBrowserService::class.java))
            }
        })
        val key = BuildConfig.MAPS_API_KEY
        KoveLog.add("app", "KoveNav starting (API key " + (if (key.isNotBlank()) "loaded" else "MISSING") + ")")
        Places.initializeWithNewPlacesApiEnabled(applicationContext, key)
        // The Places client of the whole app: the search pill, the quick chips, the stop lists,
        // the corridor sweep of the chips row and the menu search all read `KoveRuntime.search`, and
        // every one of them answers with an **empty list** when it is null (the map pill even
        // logs `cliente Places ausente`), so a search that returns nothing with a line of no
        // request in the log is this line missing. Created only after the key is in the SDK.
        KoveRuntime.search = PlacesSearch(applicationContext)
        // The toast door of the remote: `● long` cycles the three modes — there is no `✥` tile —, so it
        // is the only press that changes the mode, and the line is read at the press.
        // It is not announced from the UI: `RemoteUiScreen` composes on the main screen, on the map
        // screen and on the panel, so a toast on composition showed the mode the rider was **already**
        // in — the default at launch, or the mode of the screen just changed — instead of the switch
        // made at the press.
        RemoteControlManager.toast = { text ->
            Toast.makeText(applicationContext, text, Toast.LENGTH_SHORT).show()
        }
        // The mode of the remote survives the process kill: the manager is a singleton with no
        // context, so the door that writes the pref (`MainActivity.KEY_MODE`, with the enum name)
        // and the read of the mode at launch live here, not in the manager. The only press that changes
        // the mode is `● long` (`RemoteControlManager.switchMode`), and the
        // value read at launch is the one the rider had in the middle of the ride that killed the
        // process: modo UI, modo mapa(zoom) or modo mapa(paneo). A map mode read at launch is not
        // painted as such on the menu: the map modes only live on the screens that show a map
        // (see `RemoteControlManager.switchMode`), so the menu opens as the ring and the mode
        // comes back the moment the mapa opens.
        val prefs = PreferenceManager.getDefaultSharedPreferences(this)
        es.penlopjo.kovenav.core.TftInsetsStore.load(this)
        es.penlopjo.kovenav.core.TftSdkScaleStore.load(this)
        // La biblioteca offline se lee del disco ANTES que el conmutador de cartografía: su Flow es
        // el que dice si hay zona descargada (P4b avisa, P5b pinta). Sin esta línea la biblioteca
        // arranca vacía en cada reinicio y las zonas descargadas se olvidan.
        es.penlopjo.kovenav.core.OfflineMapsStore.init(this)
        es.penlopjo.kovenav.core.MapSourceStore.load(this)
        es.penlopjo.kovenav.core.OsmViewStore.load(this)
        KoveState.mirrorMargins.value = MirrorFrame.Margins(
            prefs.getInt(MainActivity.KEY_MIRROR_TOP, MirrorFrame.TOP_RESERVED),
            prefs.getInt(MainActivity.KEY_MIRROR_BOTTOM, MirrorFrame.BOTTOM_RESERVED),
        ).normalized()
        KoveState.androidAutoMargins.value = MirrorFrame.Margins(
            prefs.getInt(MainActivity.KEY_AUTO_TOP, MirrorFrame.TOP_RESERVED),
            prefs.getInt(MainActivity.KEY_AUTO_BOTTOM, MirrorFrame.BOTTOM_RESERVED),
        ).normalized()
        KoveState.androidAutoStretch.value = prefs.getBoolean(MainActivity.KEY_AUTO_STRETCH, true)
        KoveState.androidAutoDpi.value = prefs.getInt(MainActivity.KEY_AUTO_DPI, MirrorService.TFT_DPI)
        RemoteControlManager.modePersist = { m -> prefs.edit { putString(MainActivity.KEY_MODE, m.name) } }
        // The mode read at launch is logged here, not toasted: the toast belongs to the press (see
        // the door above), and the line of the mode read is the launch diagnosis the rider reads
        // in the field. A pref that names no mode of the enum — a first launch, an old pref,
        // a mode renamed — is modo UI, the default the ring lives in.
        val savedMode = prefs.getString(MainActivity.KEY_MODE, "")
        val modeAtLaunch = RemoteControlManager.Mode.values().firstOrNull { it.name == savedMode }
            ?: RemoteControlManager.Mode.UI
        RemoteControlManager.startMode(modeAtLaunch)
        KoveLog.add("mando", "modo al Start: ${modeAtLaunch.name} (pref KEY_MODE saved: '$savedMode')")
        NavCoordinator(this)
        // The radar census ships in the APK, so it is read on launch (the first corridor
        // search must not wait for a file), and Overpass refreshes it in background,
        // once a day, on the wifi the phone has at launch — never on the ride.
        RadarStore.init(this)
        RadarWatch.init(this)
        // El avisador común de voz y vibración (Todo T0.5): lo construyen el radar y los
        // avisos nuevos (curvas, velocidad…) con el mismo TTS y el mismo vibrador.
        RideAlerter.init(this)
        // La biblioteca de rutas y favoritos (Todo T1.2): se lee al arrancar, como el censo del
        // radar; un fichero corrupto deja la biblioteca vacía y lo dice su línea de log.
        RouteLibraryStore.init(this)
        // El roadbook OpenRally (Todo T4.2): la tira guardada se recupera al arrancar; un
        // fichero que ya no parsea deja la tira vacía y no dice nada (su línea la dice la puerta).
        RoadbookStore.init(this)
        // El roadbook en PDF (Todo T4.2, lote 5): la tira guardada (Rodibook y otros) se abre al
        // arrancar con el PdfRenderer del sistema; un fichero que ya no abre deja la tira vacía.
        PdfStripStore.init(this)
        // El vigía de la tira (Todo T4.2, lote 2c): alimenta de GPS el avance de la fila, para
        // que el móvil y la TFT pinten el mismo índice esté abierta la superficie que esté.
        RoadbookWatcher.start()
        // El vigía de la guía desde track (Todo §3.2, lote G2): misma mesa para móvil y TFT.
        TrackGuideWatcher.start()
        // El vigía de la carrera simulada (banco OFFROAD sin moto): pinta la posición a lo largo
        // de la carretera del router mientras `Simular` está ON.
        OsmSimWatcher.start()
        // Las capas de carta GPX (Todo Fase D, D5): las tracks que el rider quiere ver conviven
        // con la ruta activa; se leen al arrancar y un fichero corrupto deja la lista vacía con
        // su línea de log (la misma receta que la biblioteca).
        MapTrackStore.init(this)
        // El aviso de autonomía y repostaje (Todo T1.3): muestrea la cabecera y la ruta y publica
        // su estado; la voz sale por el avisador, así que va después de su init.
        RangeWatcher.start()
        // El valor efectivo del modo noche (Todo T1.5): deriva `nightPreference` (Día/Noche/Auto)
        // en `nightMode` con el sol; en Auto revisa cada 60 s y sin posición no cambia.
        NightWatcher.start()
        // Los parciales A/B (Todo T2.1): se restauran al arrancar (descartando la base del medidor)
        // y se alimentan de la cabecera (`bike.trip`); las puertas de reinicio viven en Ajustes.
        TripWatcher.load(this)
        TripWatcher.start()
        // El rumbo a la siguiente parada (Todo T2.1): pide el GPS (de ahí sale el bearing) y
        // recalcula la próxima parada no superada en cada fix; la carta y la TFT pintan ese dato
        // de solo lectura. Sin ruta o sin rumbo válido no publica nada.
        WaypointWatcher.start(this)
        // Las curvas peligrosas (Todo T2.6): muestrean la posición (con velocidad, T0.4) y la
        // carta, y avisan de las curvas cerradas con voz y buecer (`RideAlerter`); quedan
        // dormidas hasta que su interruptor de Ajustes enciende `curveAlertEnabled`.
        CurveWatcher.start(this)
        // Los avisos AEMET en ruta (Todo Fase D, D2): muestean el interruptor, la ruta y la carta,
        // y piden los avisos vigentes de AEMET (GeoJSON público, sin clave) cuando el interruptor
        // está encendido y hay ruta; quedan por los que pisan la carretera y hablan una vez por
        // aviso. Se callan sin ruta o con el interruptor apagado.
        AemetAlertWatcher.start()
        // El guarda de la ruta sin guía (Todo Fase D, D1): muestrea la posición (con velocidad,
        // T0.4) y la carta, y avisa con voz y buecer cuando el rider se sale de la línea o va en
        // dirección contraria rodando **sin guía**; queda dormido hasta que su interruptor de
        // Ajustes enciende `trackGuardEnabled`. Con guía del SDK o del router OSM, se calla.
        TrackWatcher.start(this)
        // La búsqueda de POI offline (Todo Fase D, D3): la fila de chips del mapa OSM lee el
        // `.map` descargado (sin red). No muestrea nada: la búsqueda la lanza el propio chip
        // (`DebouncedSearch`), y aquí sólo deja el contexto para la biblioteca de zonas.
        PoiWatcher.start(this)
        OffroadWatcher.start(this)
        // El mantenimiento (Todo T2.7): el fichero se carga al arrancar (elementos y contadores
        // del odómetro) y el watcher los mantiene vivos (rebaje con BLE, km GPS sin él) y avisa
        // al conectar la moto si hay algo debido o pronto.
        MaintenanceStore.init(this)
        MaintenanceWatcher.start(this)
        // El perfil de altitud (Todo T3.1): recalcula la gráfica y el desnivel cuando cambia la
        // ruta de la carta (desde el `<ele>` del GPX o de Valhalla `/height` si falta).
        ElevationWatcher.start()
        RadarStore.refreshDaily(this)
        KoveState.radarWatchOn.value = PreferenceManager.getDefaultSharedPreferences(this)
            .getBoolean(MainActivity.KEY_RADAR_WATCH, true)
        // La segunda pantalla de Open Headunit se quitó de la carta el 2026-12-08 (sólo se usó en
        // pruebas): su código (puerta `androidAuto`, `AndroidAutoLink`, rama de `androidAutoGate`)
        // queda inalcanzable, así que el estado arranca siempre apagado y un `android_auto=true`
        // guardado no vuelve a dialar el puerto 5000. Ver docs/android-auto.md.
        KoveState.androidAuto.value = false
        // **Android Auto, sesión única (decisión del rider 2026-12-10)**: las dos opciones arrancan
        // apagadas en cada arranque y sólo su botón las activa. El `standalone=true` guardado en
        // prefs dejaba el camino fijado a pintado entre sesiones sin que nadie pulsara nada
        // (campo 2026-12-10 16:03:58: "la opcion on fija el camino pintado" en cada encendido).
        KoveState.androidAutoStandalone.value = false
        KoveLog.add("radar", "vigilancia de radares ${if (KoveState.radarWatchOn.value) "on" else "off"}")
        // La guía del router (P6): la voz es su propia `TextToSpeech` (la del SDK no se corta),
        // la vibración es la misma puerta que el radar, y el servidor se lee de prefs, así que
        // un router propio es la misma puerta que el público.
        OsmNav.init(this)
        val osmPrefs = PreferenceManager.getDefaultSharedPreferences(this)
        KoveState.osmRouterHost.value = osmPrefs.getString(MainActivity.KEY_OSM_HOST, OsmRouter.DEFAULT_HOST)
            ?: OsmRouter.DEFAULT_HOST
        KoveLog.add("ruta", "router ${KoveState.osmRouterHost.value} · familia ${RouteFamily.labelOf(KoveState.legalPathsOnly.value)}")
        val autoConnectOn = prefs.getBoolean(BleAutoConnect.KEY_AUTO_CONNECT, BleAutoConnect.DEFAULT_ENABLED)
        KoveState.autoConnect.value = autoConnectOn
        if (autoConnectOn) BleAutoConnect.startBackgroundScan(this)
        // Los contactos del SOS (Todo T2.2) se leen al arrancar, como la biblioteca de rutas.
        SosSender.load(this)
        // La caída y el SOS (Todo T2.2): **apagado por defecto**; si el rider lo tenía
        // encendido (persistido), se reanuda aquí la vigilancia. Si Android se niega a
        // levantar un servicio en primer plano desde segundo plano (proceso arrancado sin
        // la app en primer plano), se registra y el interruptor de Ajustes puede reintentar
        // en primer plano.
        val sosOn = prefs.getBoolean(MainActivity.KEY_SOS_ENABLED, false)
        KoveState.sosEnabled.value = sosOn
        if (sosOn) {
            val started = runCatching { SosService.start(this) }
            KoveLog.add(
                "sos",
                if (started.isSuccess) "vigilancia de caída reanudada al arrancar"
                else "caída: no se pudo reanudar la vigilancia al arrancar: ${started.exceptionOrNull()?.javaClass?.simpleName}",
            )
        }
        // El remitente de mensajes en la TFT (Todo T2.5): apagado por defecto; si el rider lo
        // tenía encendido, se queda encendido — el listener de notificaciones lee el Flow, aquí
        // no hay nada que arrancar.
        KoveState.messageSenderEnabled.value =
            prefs.getBoolean(MainActivity.KEY_MESSAGE_SENDER, false)
        // Los avisos de ruta (Todo T2.6): apagados por defecto; si el rider los tenía encendidos,
        // se quedan encendidos — el watcher de curvas y el NavCoordinator leen los Flows, aquí no
        // hay nada que arrancar.
        KoveState.curveAlertEnabled.value =
            prefs.getBoolean(MainActivity.KEY_CURVE_ALERT, false)
        KoveState.speedAlertEnabled.value =
            prefs.getBoolean(MainActivity.KEY_SPEED_ALERT, false)
        KoveState.trackGuardEnabled.value =
            prefs.getBoolean(MainActivity.KEY_TRACK_GUARD, false)
        KoveState.aemetAlertsEnabled.value =
            prefs.getBoolean(MainActivity.KEY_AEMET_ALERTS, false)
    }
}
