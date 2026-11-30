package es.penlopjo.kovenav.mirror

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import es.penlopjo.kovenav.core.MapProject
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TftTileMosaicTest {
    @Test
    fun rotatedGridsCoverEveryPixelWithoutSeams() {
        val source = TftMapSource(InstrumentationRegistry.getInstrumentation().targetContext, 600, 1024)
        val tile = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
        tile.eraseColor(Color.WHITE)
        val frame = Bitmap.createBitmap(600, 1024, Bitmap.Config.ARGB_8888)
        val lat = 41.701985806
        val lng = -4.748107754
        try {
            for (zoom in intArrayOf(16, 21)) {
                for (bearing in floatArrayOf(0f, 17.5f, 45f, 89.2f, 180f, 256f, 315f)) {
                    val box = MapProject.tileBox(lat, lng, zoom, 600, 1024, bearing, cx = 266f, cy = 434f)
                    for (y in box[1]..box[3]) for (x in box[0]..box[2]) {
                        source.mem[source.key(zoom, x, y, "m")] = tile
                    }
                    source.visibleVersion++
                    frame.eraseColor(Color.BLACK)
                    source.drawTiles(Canvas(frame), lat, lng, zoom.toDouble(), 1, bearing, 266f, 434f)
                    val pixels = IntArray(600 * 1024)
                    frame.getPixels(pixels, 0, 600, 0, 0, 600, 1024)
                    assertEquals("z$zoom bearing $bearing contains seams", 0, pixels.count { it != Color.WHITE })
                }
            }
        } finally {
            source.layerBmp?.recycle()
            frame.recycle()
            tile.recycle()
        }
    }
}
