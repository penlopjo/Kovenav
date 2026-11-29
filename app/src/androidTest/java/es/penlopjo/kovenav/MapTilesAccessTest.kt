package es.penlopjo.kovenav

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import es.penlopjo.kovenav.core.MapProject
import es.penlopjo.kovenav.debug.MapTilesProbeActivity
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import kotlin.math.atan
import kotlin.math.sinh
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MapTilesAccessTest {
    @Test
    fun roadmapSessionAndTile() {
        requireOptIn()
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val key = BuildConfig.MAPS_API_KEY
        assertTrue("MAPS_API_KEY is missing", key.isNotBlank())
        val certificate = signingCertificate(context)
        val body = """{"mapType":"roadmap","language":"es-ES","region":"ES"}"""
        val session = request(context, certificate, "/v1/createSession?key=${encode(key)}", body) {
            val json = JSONObject(it.readBytes().toString(Charsets.UTF_8))
            json.getString("session")
        }
        assertTrue("Map Tiles returned an empty session", session.isNotBlank())
        request(
            context,
            certificate,
            "/v1/2dtiles/0/0/0?session=${encode(session)}&key=${encode(key)}",
        ) {
            val bitmap = BitmapFactory.decodeStream(it)
            assertNotNull("Map Tiles did not return a decodable image", bitmap)
            bitmap?.recycle()
        }
    }

    @Test
    fun composeRoadmapViewport() {
        requireOptIn()
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val key = BuildConfig.MAPS_API_KEY
        assertTrue("MAPS_API_KEY is missing", key.isNotBlank())
        val certificate = signingCertificate(context)
        val sessionBody = """{"mapType":"roadmap","language":"es-ES","region":"ES","scale":"scaleFactor2x","highDpi":true}"""
        val session = request(context, certificate, "/v1/createSession?key=${encode(key)}", sessionBody) {
            val response = JSONObject(it.readBytes().toString(Charsets.UTF_8))
            assertEquals("Unexpected tile width", 512, response.getInt("tileWidth"))
            assertEquals("Unexpected tile height", 512, response.getInt("tileHeight"))
            response.getString("session")
        }
        assertTrue("Map Tiles returned an empty session", session.isNotBlank())
        val zoom = 16
        val latitude = 40.4168
        val longitude = -3.7038
        val width = 600
        val height = 1024
        val tileSize = 512
        val center = MapProject.globalPx(latitude, longitude, zoom, tileSize)
        val box = MapProject.tileBox(latitude, longitude, zoom, width, height, 0f, tileSize)
        val worldSize = (1 shl zoom).toDouble() * tileSize
        fun longitudeAt(x: Double) = x / worldSize * 360.0 - 180.0
        fun latitudeAt(y: Double) = Math.toDegrees(atan(sinh(Math.PI * (1.0 - 2.0 * y / worldSize))))
        val north = latitudeAt(center[1] - height / 2.0)
        val south = latitudeAt(center[1] + height / 2.0)
        val west = longitudeAt(center[0] - width / 2.0)
        val east = longitudeAt(center[0] + width / 2.0)
        val auth = "session=${encode(session)}&key=${encode(key)}"
        val attribution = request(
            context, certificate,
            "/tile/v1/viewport?$auth&zoom=$zoom&north=$north&south=$south&east=$east&west=$west",
        ) { JSONObject(it.readBytes().toString(Charsets.UTF_8)).getString("copyright") }
        assertTrue("Viewport attribution is empty", attribution.isNotBlank())

        val frame = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(frame)
        val started = SystemClock.elapsedRealtime()
        var count = 0
        try {
            MapProject.tilesTransform(canvas, latitude, longitude, zoom, width, height, 0f, tileSize)
            for (y in box[1]..box[3]) {
                for (x in box[0]..box[2]) {
                    val tile = request(context, certificate, "/v1/2dtiles/$zoom/$x/$y?$auth") {
                        BitmapFactory.decodeStream(it)
                    }
                    assertNotNull("Map Tiles did not return a decodable tile", tile)
                    requireNotNull(tile)
                    try {
                        assertEquals(tileSize, tile.width)
                        assertEquals(tileSize, tile.height)
                        canvas.drawBitmap(tile, (x * tileSize).toFloat(), (y * tileSize).toFloat(), null)
                        count++
                    } finally {
                        tile.recycle()
                    }
                }
            }
            canvas.restore()
            val expected = (box[2] - box[0] + 1) * (box[3] - box[1] + 1)
            assertEquals("The viewport is incomplete", expected, count)
            Log.i("MapTilesProbe", "viewport 600x1024: $count tiles, ${SystemClock.elapsedRealtime() - started} ms, attribution available")
            for (x in intArrayOf(0, width - 1)) {
                for (y in intArrayOf(0, height - 1)) {
                    assertEquals("The viewport has a transparent corner", 255, android.graphics.Color.alpha(frame.getPixel(x, y)))
                }
            }
            if (InstrumentationRegistry.getArguments().getString("mapTilesShow") == "true") {
                showViewport(context, frame, attribution)
            }
        } finally {
            frame.recycle()
        }
    }

    private fun showViewport(context: Context, frame: Bitmap, attribution: String) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val intent = Intent(context, MapTilesProbeActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val activity = instrumentation.startActivitySync(intent) as MapTilesProbeActivity
        try {
            instrumentation.runOnMainSync { activity.show(frame, attribution) }
            instrumentation.waitForIdleSync()
            Log.i("MapTilesProbe", "viewport visible for 60 seconds")
            SystemClock.sleep(60_000)
        } finally {
            instrumentation.runOnMainSync { activity.finish() }
            instrumentation.waitForIdleSync()
        }
    }

    private fun requireOptIn() {
        assumeTrue(
            "Map Tiles probe requires explicit opt-in",
            InstrumentationRegistry.getArguments().getString("mapTilesProbe") == "true",
        )
    }

    private fun signingCertificate(context: Context): String {
        val info = context.packageManager.getPackageInfo(
            context.packageName,
            PackageManager.GET_SIGNING_CERTIFICATES,
        )
        val signatures = requireNotNull(info.signingInfo).apkContentsSigners
        assertEquals("Expected one current signing certificate", 1, signatures.size)
        return MessageDigest.getInstance("SHA-1")
            .digest(signatures.single().toByteArray())
            .joinToString("") { "%02X".format(it.toInt() and 0xff) }
    }

    private fun <T> request(
        context: Context,
        certificate: String,
        path: String,
        body: String? = null,
        read: (java.io.InputStream) -> T,
    ): T {
        val connection = URL("https://tile.googleapis.com$path").openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 20_000
            connection.readTimeout = 20_000
            connection.useCaches = false
            connection.setRequestProperty("X-Android-Package", context.packageName)
            connection.setRequestProperty("X-Android-Cert", certificate)
            if (body != null) {
                connection.requestMethod = "POST"
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            assertEquals("Map Tiles request failed", 200, connection.responseCode)
            return connection.inputStream.use(read)
        } catch (e: IOException) {
            throw AssertionError("Map Tiles request failed: ${e.javaClass.simpleName}")
        } finally {
            connection.disconnect()
        }
    }

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")
}
