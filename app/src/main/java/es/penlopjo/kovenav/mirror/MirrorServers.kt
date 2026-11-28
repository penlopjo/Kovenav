package es.penlopjo.kovenav.mirror

import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveRuntime
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.kove.KoveTcpServer
import es.penlopjo.kovenav.kove.NetworkBinding

/**
 * **Los tres servidores TCP que la TFT marca, solos.** Sale de `MirrorService.kt` por la regla dura 9 de
 * AGENTS.md: la escucha de los puertos (control 17818, vídeo 15456, heartbeat 15457) es una sola
 * responsabilidad, y toda su lectura de campo (la IP dentro del hotspot, el `EADDRINUSE`, el roaming al
 * router de casa) vive aquí. El servicio es el dueño del estado (`tcp`, `tcpHost`, `ipWaits`,
 * `hotspotSsid`), y estas funciones son la puerta que lo abre y lo cierra.
 *
 * **La regla que se conserva:** los listeners se sientan en la interfaz que la TFT puede alcanzar, nunca
 * `0.0.0.0` (Android lo enruta por datos móviles), y los puertos se reabren cuando la IP del hotspot
 * cambia, con `stop()` que cierra los sockets de escucha **ya** y un retardo antes de reabrir.
 */
internal fun MirrorService.server(): KoveTcpServer? = tcp

internal fun MirrorService.openServersWhenIp() {
        if (!KoveState.serviceRunning.value) return
        val network = NetworkBinding.findWifiNetwork(this) ?: return
        val ip = NetworkBinding.wifiIpAddress(this, network)
        if (ip.isEmpty() || ip == "0.0.0.0") {
            ipWaits += 1
            if (ipWaits > MirrorService.MAX_IP_WAITS) {
                KoveLog.add(
                    "svc",
                    "el hotspot no da IP tras ${MirrorService.MAX_IP_WAITS * 2} s: unióte al CQKY_… en " +
                        "Ajustes WiFi y pulsa Conectar otra vez",
                )
                return
            }
            KoveLog.add("svc", "sigue sin IP del hotspot, reintento $ipWaits")
            handler.postDelayed(::openServersWhenIp, 2000L)
            return
        }
        ipWaits = 0
        KoveState.wifiIp.value = ip
        KoveRuntime.wifiNetwork = network
        // The other door (`ensureServers`) may have opened the ports on this IP already: opening
        // them twice is the EADDRINUSE that left the sink on a server with no listeners.
        if (tcpHost == ip && (tcp?.listeningPorts() ?: 0) > 0) return
        KoveLog.add("svc", "IP del hotspot: $ip, se abren los puertos")
        openServersNow(ip, network)
    }

internal fun MirrorService.openServersNow(hostIp: String, network: android.net.Network?) {
        // The two doors of the ports (the startup IP poll `openServersWhenIp` and the hotspot IP
        // rebind in `ensureServers`) can arrive one second apart. The field log of 2026-11-22
        // (19:42:56 → 19:43:08) shows exactly that: `la IP … cambió a 192.168.10.2: los puertos
        // se reabren` posted the rebind 1,2 s after the startup poll, the poll opened the three
        // ports, the rebind failed with `EADDRINUSE` ×3, and `tcp` was assigned to the server
        // that bound nothing. Every encoder write went to that dead server (`sink` = `server()`),
        // `bytes` stayed 0 KB for 27 min, and the TFT kept the frame it already had.
        // So: stop whoever holds the ports **before** binding, bind synchronously off the main
        // thread, and keep the new server only when it opened at least one port. A server with
        // no listeners never becomes `tcp`.
        tcp?.stop()
        tcp = null
        KoveRuntime.tcp = null
        tcpHost = hostIp
        openServerAsync(hostIp, network)
    }

    /** `bindWithRetry` sleeps 1,5 s per failed attempt (the field rebind burned 7), so the bind
     *  runs off the main thread and the result lands back on the handler. */
internal fun MirrorService.openServerAsync(hostIp: String, network: android.net.Network?) {
        openThread?.interrupt()
        openThread = Thread {
            val server = openServers(hostIp, network)
            val bound = runCatching { server.openPorts() }.getOrDefault(0)
            handler.post { bindServerResult(hostIp, server, bound) }
        }.apply { isDaemon = true; start() }
    }

internal fun MirrorService.bindServerResult(hostIp: String, server: KoveTcpServer, bound: Int) {
        if (!KoveState.serviceRunning.value) {
            server.stop()
            return
        }
        if (bound == 0) {
            server.stop()
            tcp = null
            KoveRuntime.tcp = null
            tcpHost = ""
            KoveLog.add(
                "svc",
                "ningún puerto TFT escucha en $hostIp: la TFT no tiene a quién llamar, los puertos " +
                    "se reabren en ${MirrorService.REBIND_DELAY_MS / 1000} s",
            )
            handler.postDelayed(::openServersWhenIp, MirrorService.REBIND_DELAY_MS)
            return
        }
        tcp = server
        KoveRuntime.tcp = server
        KoveLog.add("svc", "$bound puertos TFT listening en $hostIp")
        server.startAccept()
    }

internal fun MirrorService.openServers(hostIp: String, network: android.net.Network?): KoveTcpServer {
        return KoveTcpServer(
            hostIp = hostIp,
            wifiNetwork = network,
            width = MirrorService.TFT_WIDTH,
            height = MirrorService.TFT_HEIGHT,
            videoEnabled = true,
            onVideoConnected = { _ ->
                KoveLog.add("svc", "TFT opened the video port")
                handler.post { KoveRuntime.requestSyncFrame() }
            },
            onVideoDisconnected = { KoveLog.add("svc", "TFT video closed") },
            onControlJson = { text -> KoveLog.add("TFT>", text) },
        )
    }

    /**
     * Reopening ports after a hotspot rejoin: when the phone re-joins `CQKY_…`, DHCP
     * can hand a different IP, and the old listeners (bound to the old IP) are dead.
     * Without this, the TFT never connects again and the mirroring looks frozen.
     *
     * **The check is the SSID, not the IP.** The field log shows what happens in every
     * session: a minute after joining `CQKY_…`, Android roams the phone back to the home
     * router (`la IP del hotspot cambió a 192.168.1.36`), and the ports were being
     * re-opened **on the home WiFi**, where the TFT cannot dial them. The log then read as
     * a normal re-bind, the TFT went black, and the rider had no idea the phone had left
     * the bike. So: leaving the hotspot closes the ports and says it plainly; the ports are
     * re-opened when the phone is back inside the hotspot with a new IP.
     */
internal fun MirrorService.ensureServers() {
        val ssid = NetworkBinding.wifiSsid(this)
        if (hotspotSsid.isNotEmpty() && ssid != hotspotSsid && ssid != "?") {
            if (tcp != null) {
                tcp?.stop()
                tcp = null
                KoveRuntime.tcp = null
                tcpHost = ""
                KoveState.videoConnected.value = false
                KoveState.controlConnected.value = false
            }
            if (!offHotspotLogged) {
                offHotspotLogged = true
                KoveLog.add(
                    "svc",
                    "el móvil se ha ido del hotspot: está en $ssid (la moto es $hotspotSsid) · " +
                        "los puertos TFT quedan fuera de la red de la moto, la pantalla quedará " +
                        "negra hasta volver a unirse a $hotspotSsid",
                )
            }
            return
        }
        if (ssid == hotspotSsid) offHotspotLogged = false
        val network = NetworkBinding.findWifiNetwork(this) ?: return
        val ip = NetworkBinding.wifiIpAddress(this, network)
        if (ip.isEmpty() || ip == "0.0.0.0") return
        // The safety net for the field case: a server with no listening ports cannot be the sink.
        // `openServersNow` refuses one, so this should never run; if the OS steals the ports, the
        // 5 s tick re-opens them on the hotspot interface.
        if (tcp?.listeningPorts() == 0) {
            KoveLog.add("svc", "el servidor TFT no tiene puertos listening: se reabren en $ip")
            tcp?.stop()
            tcp = null
            KoveRuntime.tcp = null
            tcpHost = ""
            KoveRuntime.wifiNetwork = network
            handler.postDelayed({ openServersNow(ip, network) }, MirrorService.REBIND_DELAY_MS)
            return
        }
        if (ip == tcpHost) return
        KoveLog.add("svc", "la IP dentro del hotspot cambió a $ip: los puertos se reabren")
        // `stop()` closes the listening sockets now (it used to leave them for the accept
        // loop to notice, up to 5 s), and the re-bind waits a beat + retries, so
        // `cannot bind port 15456: EADDRINUSE` does not kill the link for the ride.
        tcp?.stop()
        tcp = null
        KoveRuntime.tcp = null
        KoveRuntime.wifiNetwork = network
        KoveState.wifiIp.value = ip
        handler.postDelayed({ openServersNow(ip, network) }, MirrorService.REBIND_DELAY_MS)
    }
