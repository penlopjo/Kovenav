package es.penlopjo.kovenav

import android.content.Context
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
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
        assumeTrue(
            "Map Tiles probe requires explicit opt-in",
            InstrumentationRegistry.getArguments().getString("mapTilesProbe") == "true",
        )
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
