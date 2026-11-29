package es.penlopjo.kovenav

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.os.SystemClock
import android.os.PowerManager
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.Log
import androidx.compose.ui.graphics.toArgb
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import es.penlopjo.kovenav.core.MapProject
import es.penlopjo.kovenav.debug.LiveMapProbeView
import es.penlopjo.kovenav.debug.MapTilesProbeActivity
import es.penlopjo.kovenav.debug.MapTilesProbeService
import es.penlopjo.kovenav.debug.TiledMapProbeView
import es.penlopjo.kovenav.mirror.GlFrameWriter
import es.penlopjo.kovenav.ui.theme.CartDarkGray
import es.penlopjo.kovenav.ui.theme.CartWhite
import es.penlopjo.kovenav.ui.theme.KoveSp
import es.penlopjo.kovenav.ui.theme.KoveSpace
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.sin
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
        val certificate = signingCertificate(context)
        val session = viewportSession(context, certificate)
        val viewport = composeViewport(context, certificate, session, 40.4168, -3.7038, 0f)
        try {
            if (InstrumentationRegistry.getArguments().getString("mapTilesShow") == "true") {
                showViewport(context, viewport.frame, viewport.attribution)
            }
        } finally {
            viewport.frame.recycle()
        }
    }

    @Test
    fun movingRoadmapViewport() {
        requireOptIn()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val certificate = signingCertificate(context)
        val session = viewportSession(context, certificate)
        val show = InstrumentationRegistry.getArguments().getString("mapTilesShow") == "true"
        val activity = if (show) {
            instrumentation.startActivitySync(
                Intent(context, MapTilesProbeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            ) as MapTilesProbeActivity
        } else null
        var previous: Bitmap? = null
        try {
            val positions = listOf(
                Triple(40.4168, -3.7038, 0f),
                Triple(40.4190, -3.7008, 45f),
                Triple(40.4210, -3.6978, 90f),
            )
            positions.forEachIndexed { index, (latitude, longitude, bearing) ->
                val viewport = composeViewport(context, certificate, session, latitude, longitude, bearing)
                var retained = false
                try {
                    previous?.let { assertTrue("The frame did not change", !it.sameAs(viewport.frame)) }
                    if (activity != null) {
                        instrumentation.runOnMainSync { activity.show(viewport.frame, viewport.attribution) }
                        instrumentation.waitForIdleSync()
                        Log.i("MapTilesProbe", "moving frame ${index + 1} visible for 10 seconds")
                        SystemClock.sleep(10_000)
                    }
                    if (activity == null) previous?.recycle()
                    previous = viewport.frame
                    retained = true
                } finally {
                    if (!retained && activity == null) viewport.frame.recycle()
                }
            }
        } finally {
            if (activity != null) {
                instrumentation.runOnMainSync { activity.finish() }
                instrumentation.waitForIdleSync()
            } else {
                previous?.recycle()
            }
        }
    }

    @Test
    fun animateRoadmapViewport() {
        requireOptIn()
        assumeTrue(
            "Animation probe requires a visible screen",
            InstrumentationRegistry.getArguments().getString("mapTilesShow") == "true",
        )
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val certificate = signingCertificate(context)
        val session = viewportSession(context, certificate)
        val viewport = composeViewport(context, certificate, session, 40.4168, -3.7038, 0f)
        val activity = instrumentation.startActivitySync(
            Intent(context, MapTilesProbeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        ) as MapTilesProbeActivity
        try {
            instrumentation.runOnMainSync { activity.show(viewport.frame, viewport.attribution) }
            instrumentation.waitForIdleSync()
            Log.i("MapTilesProbe", "full viewport visible for 3 seconds")
            SystemClock.sleep(3_000)
            instrumentation.runOnMainSync { activity.showAnimated(viewport.frame, viewport.attribution) }
            Log.i("MapTilesProbe", "animation started")
            SystemClock.sleep(16_000)
            var stats: MapTilesProbeActivity.AnimationStats? = null
            instrumentation.runOnMainSync { stats = activity.animationStats() }
            val result = requireNotNull(stats)
            Log.i("MapTilesProbe", "animation draws ${result.draws}, progress ${result.progress}, draw interval p90 ${result.p90IntervalMs} ms")
            assertTrue("The animation did not finish", result.progress >= 1f)
            assertTrue("Too few animation draws", result.draws >= 30)
        } finally {
            instrumentation.runOnMainSync { activity.finish() }
            instrumentation.waitForIdleSync()
        }
    }

    @Test
    fun liveRoadmapViewport() {
        requireOptIn()
        assumeTrue(
            "Live map probe requires a visible screen",
            InstrumentationRegistry.getArguments().getString("mapTilesShow") == "true",
        )
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val certificate = signingCertificate(context)
        val session = viewportSession(context, certificate)
        val latitude = 40.4168
        val longitude = -3.7038
        val origin = MapProject.globalPx(latitude, longitude, 16, 512)
        val worldSize = (1 shl 16).toDouble() * 512
        val initial = composeViewport(context, certificate, session, latitude, longitude, 0f)
        val activity = instrumentation.startActivitySync(
            Intent(context, MapTilesProbeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        ) as MapTilesProbeActivity
        try {
            instrumentation.runOnMainSync { activity.showLive(initial.frame, initial.attribution) }
            instrumentation.waitForIdleSync()
            Log.i("MapTilesProbe", "live viewport started for 20 seconds")
            var updates = 0
            val requestedTiles = initial.tiles.toMutableSet()
            var newTiles = 0
            while (true) {
                SystemClock.sleep(2_000)
                var position: LiveMapProbeView.Position? = null
                instrumentation.runOnMainSync { position = activity.livePosition() }
                val captured = requireNotNull(position)
                if (captured.progress >= 0.85f) break
                val x = origin[0] + captured.x
                val y = origin[1] + captured.y
                val lng = x / worldSize * 360.0 - 180.0
                val lat = Math.toDegrees(atan(sinh(Math.PI * (1.0 - 2.0 * y / worldSize))))
                val viewport = composeViewport(context, certificate, session, lat, lng, 0f)
                newTiles += viewport.tiles.count { it !in requestedTiles }
                requestedTiles.addAll(viewport.tiles)
                instrumentation.runOnMainSync {
                    activity.updateLive(viewport.frame, viewport.attribution, captured)
                }
                updates++
                Log.i("MapTilesProbe", "live update $updates applied")
            }
            SystemClock.sleep(3_500)
            var stats: LiveMapProbeView.Stats? = null
            instrumentation.runOnMainSync { stats = activity.liveStats() }
            val result = requireNotNull(stats)
            Log.i("MapTilesProbe", "live updates $updates, new tiles $newTiles, draws ${result.draws}, progress ${result.progress}, interval p90 ${result.intervalP90Ms} ms, uncovered draws ${result.uncoveredDraws}")
            assertTrue("The camera did not complete its path", result.progress >= 1f)
            assertTrue("Too few viewport updates", updates >= 2)
            assertTrue("No new tile coordinates were requested", newTiles > 0)
            assertTrue("Too few animation draws", result.draws >= 30)
        } finally {
            instrumentation.runOnMainSync { activity.finish() }
            instrumentation.waitForIdleSync()
        }
    }

    @Test
    fun tiledRoadmapViewport() {
        requireOptIn()
        assumeTrue(
            "Tiled map probe requires a visible screen",
            InstrumentationRegistry.getArguments().getString("mapTilesShow") == "true",
        )
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val certificate = signingCertificate(context)
        val session = viewportSession(context, certificate)
        val origin = MapProject.globalPx(40.4168, -3.7038, 16, 512)
        val worldSize = (1 shl 16).toDouble() * 512
        fun coords(p: TiledMapProbeView.Snapshot): Pair<Double, Double> {
            val x = origin[0] + p.x
            val y = origin[1] + p.y
            return Math.toDegrees(atan(sinh(Math.PI * (1.0 - 2.0 * y / worldSize)))) to
                (x / worldSize * 360.0 - 180.0)
        }
        fun offsets(viewport: Viewport): Pair<Float, Float> =
            (viewport.tileLeft * 512.0 - origin[0] + 300.0).toFloat() to
                (viewport.tileTop * 512.0 - origin[1] + 512.0).toFloat()
        val initial = composeViewport(context, certificate, session, 40.4168, -3.7038, 0f, true)
        val activity = instrumentation.startActivitySync(
            Intent(context, MapTilesProbeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        ) as MapTilesProbeActivity
        try {
            val (left, top) = offsets(initial)
            instrumentation.runOnMainSync { activity.showTiled(initial.frame, initial.attribution, left, top) }
            instrumentation.waitForIdleSync()
            Log.i("MapTilesProbe", "tiled viewport started for 20 seconds")
            var displayedTiles = initial.tiles
            var updates = 0
            var newTiles = 0
            while (true) {
                SystemClock.sleep(100)
                var position: TiledMapProbeView.Snapshot? = null
                instrumentation.runOnMainSync { position = activity.tiledPosition() }
                val captured = requireNotNull(position)
                if (captured.progress >= 1f) break
                val (lat, lng) = coords(captured)
                val box = MapProject.tileBox(lat, lng, 16, 600, 1024, 0f, 512)
                val needed = (box[1]..box[3]).flatMap { y ->
                    (box[0]..box[2]).map { x -> x to y }
                }.toSet()
                if (needed == displayedTiles) continue
                val viewport = composeViewport(context, certificate, session, lat, lng, 0f, true)
                newTiles += viewport.tiles.count { it !in displayedTiles }
                displayedTiles = viewport.tiles
                val (nextLeft, nextTop) = offsets(viewport)
                instrumentation.runOnMainSync {
                    activity.updateTiled(viewport.frame, viewport.attribution, nextLeft, nextTop)
                }
                updates++
                Log.i("MapTilesProbe", "tiled update $updates applied")
            }
            instrumentation.waitForIdleSync()
            var stats: TiledMapProbeView.Stats? = null
            instrumentation.runOnMainSync { stats = activity.tiledStats() }
            val result = requireNotNull(stats)
            Log.i("MapTilesProbe", "tiled updates $updates, new tiles $newTiles, draws ${result.draws}, progress ${result.progress}, interval p90 ${result.intervalP90Ms} ms, uncovered draws ${result.uncoveredDraws}")
            assertTrue("The camera did not complete its path", result.progress >= 1f)
            assertTrue("No new tile coordinates were requested", newTiles > 0)
            assertTrue("Too few animation draws", result.draws >= 30)
            assertTrue("Too many draws with uncovered edges", result.uncoveredDraws * 4 < result.draws)
        } finally {
            instrumentation.runOnMainSync { activity.finish() }
            instrumentation.waitForIdleSync()
        }
    }

    @Test
    fun screenOffRoadmapViewport() {
        requireOptIn()
        assumeTrue(
            "Screen-off probe requires explicit opt-in",
            InstrumentationRegistry.getArguments().getString("mapTilesSleep") == "true",
        )
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val power = context.getSystemService(PowerManager::class.java)
        val certificate = signingCertificate(context)
        val session = viewportSession(context, certificate)
        val initial = composeViewport(context, certificate, session, 40.4168, -3.7038, 0f)
        val activity = instrumentation.startActivitySync(
            Intent(context, MapTilesProbeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        ) as MapTilesProbeActivity
        val service = Intent(context, MapTilesProbeService::class.java)
        MapTilesProbeService.started = CountDownLatch(1)
        try {
            instrumentation.runOnMainSync {
                activity.show(initial.frame, initial.attribution)
                activity.allowScreenOff()
                context.startForegroundService(service)
            }
            assertTrue("Probe service did not start", MapTilesProbeService.started.await(10, TimeUnit.SECONDS))
            Log.i("MapTilesProbe", "screen-off probe waiting for display timeout")
            val deadline = SystemClock.elapsedRealtime() + 100_000
            while (power.isInteractive && SystemClock.elapsedRealtime() < deadline) {
                SystemClock.sleep(500)
            }
            assertTrue("The display did not turn off", !power.isInteractive)
            Log.i("MapTilesProbe", "screen-off probe entered non-interactive state")
            repeat(3) { index ->
                SystemClock.sleep(3_000)
                assertTrue("The display woke before the request", !power.isInteractive)
                val viewport = composeViewport(
                    context, certificate, session, 40.4168, -3.7038 + (index + 1) * 0.0004, 0f,
                )
                assertTrue("The display woke during the request", !power.isInteractive)
                instrumentation.runOnMainSync { activity.show(viewport.frame, viewport.attribution) }
                Log.i("MapTilesProbe", "screen-off viewport ${index + 1} composed while non-interactive")
            }
        } finally {
            context.stopService(service)
            instrumentation.runOnMainSync { activity.finish() }
            instrumentation.waitForIdleSync()
        }
    }

    @Test
    fun encodeRoadmapViewport() {
        requireOptIn()
        assumeTrue(
            "Video probe requires explicit opt-in",
            InstrumentationRegistry.getArguments().getString("mapTilesEncode") == "true",
        )
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val physical = InstrumentationRegistry.getArguments().getString("mapTilesPhysical") == "true"
        val physicalNetwork = if (physical) MapVideoPhysicalProbe.preflight(context) else null
        val certificate = signingCertificate(context)
        val session = viewportSession(context, certificate)
        val viewport = composeViewport(context, certificate, session, 40.4168, -3.7038, 0f)
        var frame: Bitmap? = null
        try {
            val (rendered, mapHeight) = videoFrame(viewport)
            frame = rendered
            if (physical) {
                MapVideoPhysicalProbe.show(context, rendered, requireNotNull(physicalNetwork))
            } else if (InstrumentationRegistry.getArguments().getString("mapTilesKoveTcp") == "true") {
                MapVideoKoveTcpProbe.verify(context, rendered, mapHeight)
            } else if (InstrumentationRegistry.getArguments().getString("mapTilesPump") == "true") {
                if (InstrumentationRegistry.getArguments().getString("mapTilesPumpSleep") == "true") {
                    val refresh = InstrumentationRegistry.getArguments().getString("mapTilesPumpRefresh") == "true"
                    val live = InstrumentationRegistry.getArguments().getString("mapTilesPumpLive") == "true"
                    assertTrue("Live pump probe requires mapTilesPumpRefresh=true", !live || refresh)
                    MapVideoScreenOffProbe.verify(context, rendered, mapHeight, if (refresh) {
                        {
                            val updated = composeViewport(context, certificate, session, 40.4168, -3.6978, 0f)
                            try {
                                assertTrue("Refreshed map is unchanged", !viewport.frame.sameAs(updated.frame))
                                videoFrame(updated)
                            } finally {
                                updated.frame.recycle()
                            }
                        }
                    } else null, live = live)
                } else {
                    MapVideoPumpProbe.verify(context, rendered, mapHeight)
                }
            } else {
                encodeProbeFrame(rendered, mapHeight)
            }
        } finally {
            frame?.recycle()
            viewport.frame.recycle()
        }
    }

    private fun videoFrame(viewport: Viewport): Pair<Bitmap, Int> {
        val frame = Bitmap.createBitmap(600, 1024, Bitmap.Config.ARGB_8888)
        var completed = false
        try {
            val canvas = Canvas(frame)
            canvas.drawColor(CartDarkGray.toArgb())
            val padding = (KoveSpace.SM * 2f).toInt()
            val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = CartWhite.toArgb()
                textSize = KoveSp.META * 2f
            }
            val credit = StaticLayout.Builder.obtain(
                viewport.attribution, 0, viewport.attribution.length, paint, frame.width - padding * 2,
            ).setAlignment(Layout.Alignment.ALIGN_NORMAL).build()
            val labelHeight = paint.fontMetrics.descent - paint.fontMetrics.ascent
            val footerHeight = (credit.height + labelHeight + padding * 3).toInt()
            assertTrue("Attribution does not fit on the frame", footerHeight < frame.height / 2)
            val mapHeight = frame.height - footerHeight
            canvas.save()
            canvas.clipRect(0, 0, frame.width, mapHeight)
            val scale = mapHeight.toFloat() / viewport.frame.height
            canvas.translate((frame.width - viewport.frame.width * scale) / 2f, 0f)
            canvas.scale(scale, scale)
            canvas.drawBitmap(viewport.frame, 0f, 0f, null)
            canvas.restore()
            canvas.drawText("Google Maps", padding.toFloat(), mapHeight + padding - paint.fontMetrics.ascent, paint)
            canvas.save()
            canvas.translate(padding.toFloat(), mapHeight + padding * 2f + labelHeight)
            credit.draw(canvas)
            canvas.restore()
            completed = true
            return frame to mapHeight
        } finally {
            if (!completed) frame.recycle()
        }
    }

    private fun encodeProbeFrame(frame: Bitmap, mapHeight: Int) {
        val decode = InstrumentationRegistry.getArguments().getString("mapTilesDecode") == "true"
        val packets = mutableListOf<MapVideoDecodeProbe.Packet>()
        var outputFormat: MediaFormat? = null
        val format = MediaFormat.createVideoFormat("video/avc", frame.width, frame.height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, frame.width * frame.height * 2)
            setInteger(MediaFormat.KEY_FRAME_RATE, 30)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }
        val codec = MediaCodec.createEncoderByType("video/avc")
        try {
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            val surface = codec.createInputSurface()
            try {
                codec.start()
                val writer = GlFrameWriter(surface, frame.width, frame.height)
                try {
                    writer.init()
                    assertTrue("GL initialization failed: ${writer.lastError}", writer.lastError.isEmpty())
                    val info = MediaCodec.BufferInfo()
                    var encodedFrames = 0
                    var keyframes = 0
                    var bytes = 0L
                    val deadline = SystemClock.elapsedRealtime() + 5_000
                    while (SystemClock.elapsedRealtime() < deadline && (encodedFrames < 10 || keyframes == 0)) {
                        writer.paint(frame)
                        assertTrue("GL paint failed: ${writer.lastError}", writer.lastError.isEmpty())
                        var index = codec.dequeueOutputBuffer(info, 20_000)
                        if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED && decode) {
                            outputFormat = codec.outputFormat
                            index = codec.dequeueOutputBuffer(info, 0)
                        }
                        while (index >= 0) {
                            if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                                encodedFrames++
                                bytes += info.size
                                if (info.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME != 0) keyframes++
                                if (decode) {
                                    val buffer = requireNotNull(codec.getOutputBuffer(index))
                                    buffer.position(info.offset)
                                    buffer.limit(info.offset + info.size)
                                    val data = ByteArray(info.size)
                                    buffer.get(data)
                                    packets.add(MapVideoDecodeProbe.Packet(data, info.presentationTimeUs, info.flags))
                                }
                            }
                            codec.releaseOutputBuffer(index, false)
                            index = codec.dequeueOutputBuffer(info, 0)
                        }
                        SystemClock.sleep(33)
                    }
                    Log.i("MapTilesProbe", "video GL paints ${writer.framesPainted}, encoded frames $encodedFrames, keyframes $keyframes, bytes $bytes")
                    assertTrue("GL did not paint enough frames", writer.framesPainted >= 10)
                    assertTrue("H.264 did not produce enough frames", encodedFrames >= 10)
                    assertTrue("H.264 did not produce a keyframe", keyframes > 0)
                    if (decode) {
                        MapVideoDecodeProbe.verify(frame, mapHeight, requireNotNull(outputFormat), packets)
                    }
                } finally {
                    writer.release()
                }
            } finally {
                surface.release()
            }
        } finally {
            codec.release()
        }
    }

    private data class Viewport(
        val frame: Bitmap,
        val attribution: String,
        val tiles: Set<Pair<Int, Int>>,
        val tileLeft: Int,
        val tileTop: Int,
    )

    private fun viewportSession(context: Context, certificate: String): String {
        val key = BuildConfig.MAPS_API_KEY
        assertTrue("MAPS_API_KEY is missing", key.isNotBlank())
        val sessionBody = """{"mapType":"roadmap","language":"es-ES","region":"ES","scale":"scaleFactor2x","highDpi":true}"""
        val session = request(context, certificate, "/v1/createSession?key=${encode(key)}", sessionBody) {
            val response = JSONObject(it.readBytes().toString(Charsets.UTF_8))
            assertEquals("Unexpected tile width", 512, response.getInt("tileWidth"))
            assertEquals("Unexpected tile height", 512, response.getInt("tileHeight"))
            response.getString("session")
        }
        assertTrue("Map Tiles returned an empty session", session.isNotBlank())
        return session
    }

    private fun composeViewport(
        context: Context,
        certificate: String,
        session: String,
        latitude: Double,
        longitude: Double,
        bearing: Float,
        fullTiles: Boolean = false,
    ): Viewport {
        val zoom = 16
        val width = 600
        val height = 1024
        val tileSize = 512
        val center = MapProject.globalPx(latitude, longitude, zoom, tileSize)
        val box = MapProject.tileBox(latitude, longitude, zoom, width, height, bearing, tileSize)
        val worldSize = (1 shl zoom).toDouble() * tileSize
        fun longitudeAt(x: Double) = x / worldSize * 360.0 - 180.0
        fun latitudeAt(y: Double) = Math.toDegrees(atan(sinh(Math.PI * (1.0 - 2.0 * y / worldSize))))
        val radians = Math.toRadians(bearing.toDouble())
        val halfWidth = width / 2.0 * abs(cos(radians)) + height / 2.0 * abs(sin(radians))
        val halfHeight = width / 2.0 * abs(sin(radians)) + height / 2.0 * abs(cos(radians))
        val north = latitudeAt(if (fullTiles) box[1].toDouble() * tileSize else center[1] - halfHeight)
        val south = latitudeAt(if (fullTiles) (box[3] + 1.0) * tileSize else center[1] + halfHeight)
        val west = longitudeAt(if (fullTiles) box[0].toDouble() * tileSize else center[0] - halfWidth)
        val east = longitudeAt(if (fullTiles) (box[2] + 1.0) * tileSize else center[0] + halfWidth)
        val auth = "session=${encode(session)}&key=${encode(BuildConfig.MAPS_API_KEY)}"
        val attribution = request(
            context, certificate,
            "/tile/v1/viewport?$auth&zoom=$zoom&north=$north&south=$south&east=$east&west=$west",
        ) { JSONObject(it.readBytes().toString(Charsets.UTF_8)).getString("copyright") }
        assertTrue("Viewport attribution is empty", attribution.isNotBlank())

        val frameWidth = if (fullTiles) (box[2] - box[0] + 1) * tileSize else width
        val frameHeight = if (fullTiles) (box[3] - box[1] + 1) * tileSize else height
        val frame = Bitmap.createBitmap(frameWidth, frameHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(frame)
        val started = SystemClock.elapsedRealtime()
        var count = 0
        var completed = false
        try {
            if (fullTiles) {
                canvas.save()
            } else {
                MapProject.tilesTransform(canvas, latitude, longitude, zoom, width, height, bearing, tileSize)
            }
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
                        val drawX = if (fullTiles) (x - box[0]) * tileSize else x * tileSize
                        val drawY = if (fullTiles) (y - box[1]) * tileSize else y * tileSize
                        canvas.drawBitmap(tile, drawX.toFloat(), drawY.toFloat(), null)
                        count++
                    } finally {
                        tile.recycle()
                    }
                }
            }
            canvas.restore()
            val expected = (box[2] - box[0] + 1) * (box[3] - box[1] + 1)
            assertEquals("The viewport is incomplete", expected, count)
            Log.i("MapTilesProbe", "viewport 600x1024 bearing $bearing: $count tiles, ${SystemClock.elapsedRealtime() - started} ms, attribution available")
            for (x in intArrayOf(0, frameWidth - 1)) {
                for (y in intArrayOf(0, frameHeight - 1)) {
                    assertEquals("The viewport has a transparent corner", 255, android.graphics.Color.alpha(frame.getPixel(x, y)))
                }
            }
            completed = true
            val tiles = (box[1]..box[3]).flatMap { y ->
                (box[0]..box[2]).map { x -> x to y }
            }.toSet()
            return Viewport(frame, attribution, tiles, box[0], box[1])
        } finally {
            if (!completed) frame.recycle()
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
