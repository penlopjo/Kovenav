package es.penlopjo.kovenav

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.debug.MapTilesProbeActivity
import es.penlopjo.kovenav.debug.MapTilesProbeService
import es.penlopjo.kovenav.kove.KoveTcpServer
import es.penlopjo.kovenav.kove.NetworkBinding
import es.penlopjo.kovenav.mirror.GlFrameWriter
import es.penlopjo.kovenav.mirror.PresentationEncoder
import java.io.OutputStream
import java.net.Inet4Address
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue

internal object MapVideoPhysicalProbe {
    data class Target(val network: Network, val address: String, val ssid: String)

    fun validTarget(expected: String, actual: String, address: String): Boolean =
        expected.startsWith("CQKY_", ignoreCase = true) && expected.length > 5 &&
            actual == expected && address.isNotBlank() && address != "0.0.0.0"

    fun preflight(context: Context): Target {
        val args = InstrumentationRegistry.getArguments()
        assertTrue("Physical probe needs explicit authorization", args.getString("mapTilesPhysicalConsent") == "true")
        assertTrue("Stop MirrorService before using the physical probe", !KoveState.serviceRunning.value)
        val expected = requireNotNull(args.getString("mapTilesPhysicalSsid")) { "Bike SSID is required" }
        val manager = context.getSystemService(ConnectivityManager::class.java)
        val network = requireNotNull(NetworkBinding.findWifiNetwork(context)) { "Bike Wi-Fi is not connected" }
        val address = manager.getLinkProperties(network)?.linkAddresses
            ?.map { it.address }
            ?.firstOrNull { it is Inet4Address && !it.isLoopbackAddress && !it.isAnyLocalAddress }
            ?.hostAddress ?: ""
        val actual = NetworkBinding.wifiSsid(context)
        assertTrue("Wi-Fi does not match the explicitly selected bike or has no IPv4 address",
            validTarget(expected, actual, address))
        val active = requireNotNull(manager.activeNetwork) { "No default internet network" }
        val capabilities = manager.getNetworkCapabilities(active)
        assertTrue("Default network is not validated for internet",
            capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true &&
                capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED))
        return Target(network, address, actual)
    }

    fun show(context: Context, frame: Bitmap, target: Target) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val activity = instrumentation.startActivitySync(
            Intent(context, MapTilesProbeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        ) as MapTilesProbeActivity
        val service = Intent(context, MapTilesProbeService::class.java)
        MapTilesProbeService.started = CountDownLatch(1)
        val power = context.getSystemService(PowerManager::class.java)
        val encoderRef = AtomicReference<PresentationEncoder>()
        val videoOutput = AtomicReference<OutputStream>()
        val videoBytes = AtomicLong()
        val server = KoveTcpServer(
            target.address, target.network, frame.width, frame.height,
            onVideoConnected = {
                videoOutput.set(it)
                encoderRef.get()?.requestSyncFrame()
            },
            onVideoDisconnected = {
                videoOutput.set(null)
                Log.i("MapTilesProbe", "physical TFT video disconnected")
            },
        )
        try {
            instrumentation.runOnMainSync {
                activity.allowScreenOff()
                context.startForegroundService(service)
            }
            assertTrue("Probe service did not start", MapTilesProbeService.started.await(10, TimeUnit.SECONDS))
            checkNetwork(context, target)
            assertTrue("MirrorService started during the probe", !KoveState.serviceRunning.value)
            assertEquals("Physical probe could not bind all TFT ports", 3, server.openPorts())
            server.startAccept()
            val encoder = PresentationEncoder(
                context, frame.width, frame.height, 320, 30, 2, 5, frame.width, frame.height,
                sink = {
                    val sent = server.writeVideo(it)
                    if (sent) videoBytes.addAndGet(it.size.toLong())
                    sent
                },
            )
            encoderRef.set(encoder)
            try {
                assertTrue("Production encoder did not start", encoder.ensureCodec())
                val writer = GlFrameWriter(requireNotNull(encoder.probeSurface()), frame.width, frame.height)
                try {
                    writer.init()
                    assertTrue("GL initialization failed: ${writer.lastError}", writer.lastError.isEmpty())
                    val end = SystemClock.elapsedRealtime() + 60_000
                    var nextCheck = 0L
                    var connected = false
                    var screenOffFrames = 0
                    Log.i("MapTilesProbe", "physical TFT probe started, fixed simulated map, 60 second limit")
                    while (SystemClock.elapsedRealtime() < end) {
                        val now = SystemClock.elapsedRealtime()
                        if (now >= nextCheck) {
                            checkNetwork(context, target)
                            assertTrue("MirrorService started during the probe", !KoveState.serviceRunning.value)
                            encoder.requestSyncFrame()
                            nextCheck = now + 1_000
                        }
                        writer.paint(frame)
                        assertTrue("GL paint failed: ${writer.lastError}", writer.lastError.isEmpty())
                        if (!power.isInteractive) screenOffFrames++
                        connected = connected || server.isVideoConnected()
                        SystemClock.sleep(33)
                    }
                    Log.i("MapTilesProbe", "physical TFT probe ended, video connected $connected, video bytes ${videoBytes.get()}, non-interactive paints $screenOffFrames")
                    assertTrue("TFT did not connect or accept video bytes", connected && videoBytes.get() > 0)
                } finally {
                    writer.release()
                }
            } finally {
                encoderRef.set(null)
                try {
                    videoOutput.getAndSet(null)?.close()
                } finally {
                    server.stop()
                    encoder.stop()
                }
            }
        } finally {
            server.stop()
            context.stopService(service)
            instrumentation.runOnMainSync { activity.finish() }
            instrumentation.waitForIdleSync()
        }
    }

    private fun checkNetwork(context: Context, target: Target) {
        val manager = context.getSystemService(ConnectivityManager::class.java)
        assertTrue("Bike Wi-Fi changed during the probe",
            NetworkBinding.findWifiNetwork(context) == target.network &&
                NetworkBinding.wifiSsid(context) == target.ssid &&
                manager.getLinkProperties(target.network)?.linkAddresses?.any {
                    it.address.hostAddress == target.address
                } == true)
    }
}
