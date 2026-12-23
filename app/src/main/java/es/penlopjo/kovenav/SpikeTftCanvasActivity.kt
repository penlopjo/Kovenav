package es.penlopjo.kovenav

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Bundle
import android.view.Gravity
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
import java.io.FileOutputStream

/**
 * T4.1 SPIKE (desechable, no es producto): pinta un `.map` de Mapsforge en un lienzo FIJO de
 * 600×1024 px —la resolución de la TFT de la Kove— para validar que el render vectorial funciona
 * al tamaño de la TFT **antes** de programar la feature de mapas offline. La superficie del móvil
 * ya está validada (`SpikeMapViewActivity`); esta simula la TFT: un `MapView` de 600×1024 y, cuando
 * llegan las teselas (~4 s), un volcado a `tft_mapsforge_spike.png` en el directorio externo de la
 * app. **No** toca `MirrorService` (el camino de pintado de producto). Se lanza por adb:
 * `am start -n es.penlopjo.kovenav/.SpikeTftCanvasActivity`. Se borra cuando el pintado esté validado.
 */
class SpikeTftCanvasActivity : Activity() {

    private var mapView: MapView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Igual que el spike del móvil: la GraphicFactory se crea SIEMPRE con un context real
        // (INSTANCE nace con context nulo, así que comprobar `== null` no basta). applicationContext
        // tiene cacheDir/assets/resources y, al ser estática la fábrica, no fuga la Activity.
        AndroidGraphicFactory.createInstance(applicationContext)
        // El MapView va FIJO a 600×1024 px: el lienzo de la TFT, no la pantalla del móvil.
        val container = FrameLayout(this)
        val mv = MapView(this)
        container.addView(mv, FrameLayout.LayoutParams(TFT_W, TFT_H, Gravity.CENTER))
        setContentView(container)
        mapView = mv

        val mapFile = File(getExternalFilesDir(null), MAP_FILE_NAME)
        if (!mapFile.exists()) {
            KoveLog.add("spike-tft", "no hay .map en ${mapFile.absolutePath} (súbelo con adb push)")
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
                KoveLog.add("spike-tft", "mapa cargado: ${mapFile.name} (${mapFile.length()} bytes)")
            }.onFailure {
                KoveLog.add("spike-tft", "el .map no se pudo cargar: ${it.message}")
                Toast.makeText(this, "el .map no carga: ${it.message}", Toast.LENGTH_LONG).show()
            }
        }
        // Valladolid; z12 igual que el spike del móvil: mismo detalle, menos área a 600 px.
        mv.setCenter(LatLong(41.6565, -4.7237))
        mv.setZoomLevel(12.toByte())
        mv.repaint()
        KoveLog.add("spike-tft", "MapView 600x1024 arriba, centro Valladolid z12")

        // El volcado espera a que lleguen las teselas (el render de Mapsforge es asíncrono): pinta
        // el MapView en un canvas software de 600×1024 —el tipo de lienzo del bucle de pintado— y
        // lo guarda a PNG para mirar el resultado en el PC.
        mv.postDelayed({ snapshotToPng(mv) }, SNAPSHOT_DELAY_MS)
    }

    /** Dibuja el MapView en un bitmap 600×1024 y lo guarda; el tamaño del PNG delata si pintó. */
    private fun snapshotToPng(mv: MapView) {
        runCatching {
            val bmp = Bitmap.createBitmap(TFT_W, TFT_H, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            mv.draw(canvas)
            val out = File(getExternalFilesDir(null), SNAPSHOT_NAME)
            FileOutputStream(out).use { check(bmp.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            val bytes = out.length()
            bmp.recycle()
            KoveLog.add("spike-tft", "snapshot $SNAPSHOT_NAME: $bytes bytes")
            Toast.makeText(this, "snapshot: $bytes bytes", Toast.LENGTH_LONG).show()
        }.onFailure {
            KoveLog.add("spike-tft", "el snapshot falló: ${it.message}")
        }
    }

    override fun onDestroy() {
        mapView?.destroy()
        mapView = null
        super.onDestroy()
    }

    private companion object {
        const val MAP_FILE_NAME = "castilla-y-leon.map"
        const val SNAPSHOT_NAME = "tft_mapsforge_spike.png"

        /** Lienzo de la Kove 800X: 600×1024 px (el de `MirrorService.TFT_WIDTH/HEIGHT`). */
        const val TFT_W = 600
        const val TFT_H = 1024

        /** Máximo de teselas en caché (InMemoryTileCache cuenta entradas, no bytes). */
        const val TILE_CACHE = 200

        /** Margen dado a las teselas asíncronas antes de volcar. */
        const val SNAPSHOT_DELAY_MS = 4_000L
    }
}