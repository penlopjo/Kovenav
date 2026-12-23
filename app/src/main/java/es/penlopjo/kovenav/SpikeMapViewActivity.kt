package es.penlopjo.kovenav

import android.app.Activity
import android.os.Bundle
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.Toast
import es.penlopjo.kovenav.core.KoveLog
import org.mapsforge.core.model.LatLong
import org.mapsforge.map.android.graphics.AndroidGraphicFactory
import org.mapsforge.map.android.view.MapView
import org.mapsforge.map.layer.cache.InMemoryTileCache
import org.mapsforge.map.layer.renderer.TileRendererLayer
import org.mapsforge.map.reader.MapFile
import org.mapsforge.map.rendertheme.internal.MapsforgeThemes
import java.io.File

/**
 * T4.1 SPIKE (desechable, no es producto): pinta un `.map` de Mapsforge en la pantalla del
 * móvil para validar que el render vectorial (el Castilla y León de BBBike, estilo OSMARENDER)
 * funciona **antes** de programar la feature de mapas offline. Se lanza por adb:
 * `am start -n es.penlopjo.kovenav/.SpikeMapViewActivity`. El `.map` debe estar en el
 * directorio externo de la app (subido con adb push). Se borra cuando el pintado esté validado.
 */
class SpikeMapViewActivity : Activity() {

    private var mapView: MapView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Mapsforge exige la GraphicFactory antes de cualquier MapView. OJO: INSTANCE nace con
        // context nulo (`new AndroidGraphicFactory(null)`), así que comprobar `== null` no basta:
        // hay que crearla SIEMPRE con un context real (si no, el renderizador revienta en
        // getCacheDir()). applicationContext tiene cacheDir/assets/resources y, al ser estática la
        // fábrica, no fuga la Activity.
        AndroidGraphicFactory.createInstance(applicationContext)
        // El MapView rellena la pantalla (envuelto para fijar MATCH_PARENT sin depender del tema).
        val container = FrameLayout(this)
        val mv = MapView(this)
        container.addView(
            mv,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
        setContentView(container)
        mapView = mv

        val mapFile = File(getExternalFilesDir(null), MAP_FILE_NAME)
        if (!mapFile.exists()) {
            KoveLog.add("spike", "no hay .map en ${mapFile.absolutePath} (súbelo con adb push)")
            Toast.makeText(this, "haz adb push de $MAP_FILE_NAME", Toast.LENGTH_LONG).show()
        } else {
            runCatching {
                val store = MapFile(mapFile)
                val layer = TileRendererLayer(
                    InMemoryTileCache(TILE_CACHE),
                    store,
                    mv.model.mapViewPosition,
                    AndroidGraphicFactory.INSTANCE,
                )
                // OSMARENDER casa con el estilo «osm» con el que BBBike genera el .map.
                layer.setXmlRenderTheme(MapsforgeThemes.OSMARENDER)
                mv.addLayer(layer)
                KoveLog.add("spike", "mapa cargado: ${mapFile.name} (${mapFile.length()} bytes)")
            }.onFailure {
                KoveLog.add("spike", "el .map no se pudo cargar: ${it.message}")
                Toast.makeText(this, "el .map no carga: ${it.message}", Toast.LENGTH_LONG).show()
            }
        }
        // Valladolid; z12 = ciudad y alrededores, suficiente para ver si el render funciona.
        mv.setCenter(LatLong(41.6565, -4.7237))
        mv.setZoomLevel(12.toByte())
        mv.repaint()
        KoveLog.add("spike", "MapView arriba, centro Valladolid z12")
    }

    override fun onDestroy() {
        mapView?.destroy()
        mapView = null
        super.onDestroy()
    }

    private companion object {
        const val MAP_FILE_NAME = "castilla-y-leon.map"

        /** Máximo de teselas en caché (InMemoryTileCache cuenta entradas, no bytes). */
        const val TILE_CACHE = 200
    }
}