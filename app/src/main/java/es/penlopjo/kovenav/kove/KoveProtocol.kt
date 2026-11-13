package es.penlopjo.kovenav.kove

import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import org.json.JSONObject
import java.util.Locale
import java.util.TimeZone

/**
 * Wire protocol of the Kove TFT dashboard (ported from the open source KoveMirror
 * project and cleaned up).
 *
 * BLE GATT service + three TCP ports served by the phone:
 *  - 17818 control (framed JSON + binary commands, handshake, TBT HUD)
 *  - 15456 video   (69 byte size header, then raw H.264 NAL stream)
 *  - 15457 heartbeat (2 s keep alive)
 */
object KoveProtocol {
    // TCP ports the TFT connects to on the phone.
    const val PORT_CONTROL = 17818
    const val PORT_VIDEO = 15456
    const val PORT_HEARTBEAT = 15457

    // Framing of control JSON: EE FD <len 4 bytes BE> <payload> FF
    const val FRAME_HEAD_HIGH = 0xEE.toByte()
    const val FRAME_HEAD_LOW = 0xFD.toByte()
    const val FRAME_TAIL = 0xFF.toByte()

    val HEARTBEAT_PACKET = byteArrayOf(0x02, 0x01, 0x00, 0x00, 0x00, 0x00)

    fun frameJson(json: JSONObject): ByteArray = frameJson(json.toString())

    fun frameJson(payload: String): ByteArray {
        val body = payload.toByteArray(StandardCharsets.UTF_8)
        val len = body.size
        val buf = ByteArray(2 + 4 + len + 1)
        buf[0] = FRAME_HEAD_HIGH
        buf[1] = FRAME_HEAD_LOW
        buf[2] = ((len shr 24) and 0xFF).toByte()
        buf[3] = ((len shr 16) and 0xFF).toByte()
        buf[4] = ((len shr 8) and 0xFF).toByte()
        buf[5] = (len and 0xFF).toByte()
        System.arraycopy(body, 0, buf, 6, len)
        buf[6 + len] = FRAME_TAIL
        return buf
    }

    /** 69 byte header announcing the streaming resolution on port 15456. */
    fun videoSizeHeader(width: Int, height: Int, name: String = "android"): ByteArray {
        val buf = ByteArray(69)
        val nameBytes = name.toByteArray(StandardCharsets.UTF_8)
        System.arraycopy(nameBytes, 0, buf, 0, minOf(nameBytes.size, 65))
        buf[65] = ((width shr 8) and 0xFF).toByte()
        buf[66] = (width and 0xFF).toByte()
        buf[67] = ((height shr 8) and 0xFF).toByte()
        buf[68] = (height and 0xFF).toByte()
        return buf
    }

    fun pingPacket(): ByteArray = byteArrayOf(0x01, 0x01, 0x00, 0x00, 0x00, 0x00)

    /** cmd 0x17 with payload 0x02 = ask the TFT to open the mirroring session. */
    fun startMirroringPacket(): ByteArray =
        byteArrayOf(0x01, 0x17, 0x00, 0x00, 0x00, 0x04, 0x00, 0x00, 0x00, 0x02)

    fun emailPacket(email: String): ByteArray {
        val header = byteArrayOf(0x01, 0x12, 0x00, 0x00, 0x01, 0x00)
        val body = ByteArray(256)
        val bytes = email.toByteArray(StandardCharsets.UTF_8)
        System.arraycopy(bytes, 0, body, 0, minOf(bytes.size, 256))
        return header + body
    }

    fun packet(vararg command: Int): ByteArray = command.map { it.toByte() }.toByteArray()

    fun timeString(): String {
        val sdf = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT)
        sdf.timeZone = TimeZone.getDefault()
        return sdf.format(java.util.Date())
    }

    fun pairRequest(): JSONObject = JSONObject()
        .put("msg_id", 27).put("func", "PAIR").put("act", "get_pairinfo")

    fun versionRequest(): JSONObject = JSONObject().put("msg_id", 13)

    fun languageRequest(language: Int = 2): JSONObject = JSONObject()
        .put("msg_id", 25).put("msg_type", 18).put("msg_source", 2).put("language", language)

    fun clockSync(tag: Int): JSONObject = JSONObject()
        .put("msg_id", 11).put("time", timeString()).put("tag", tag)

    /** msg_type 23 = screen mirroring flag, 21 = DVR recording flag, 24 = heartbeat. */
    fun mirrorFlag(): JSONObject = JSONObject()
        .put("msg_id", 25).put("msg_type", 23).put("msg_source", 2).put("status", 1)

    fun dvrFlag(): JSONObject = JSONObject()
        .put("msg_id", 25).put("msg_type", 21).put("msg_source", 2).put("status", 1)

    fun bleHeartbeat(): JSONObject = JSONObject()
        .put("msg_id", 25).put("msg_type", 24).put("msg_source", 2).put("status", 1)

    fun tucGet(): JSONObject = JSONObject()
        .put("msg_id", 27).put("func", "TUC").put("act", "GET")

    fun insideNavi(query: Int): JSONObject = JSONObject()
        .put("msg_id", 27).put("func", "INSIDENAVI").put("query", query)

    fun carInfo(): JSONObject = JSONObject()
        .put("msg_id", 27).put("func", "CAR_INFO").put("act", "get_car_info")

    /**
     * Turn-by-turn payload for the native Kove HUD.
     *
     * The Kove field names come from the legacy ThinkerRide protocol:
     * `cur_retain_distance` = distance to the next maneuver, `path_retain_distance` =
     * distance to destination, `remain_time` = ETA as a unix timestamp,
     * `retain_rate` = progress percentage.
     */
    /** Incoming call popup on the Kove dash (`msg_id` 3). */
    fun callJson(name: String, number: String): JSONObject =
        JSONObject().put("msg_id", 3).put("name", name).put("number", number)

    /** Music metadata for the Kove dash music player. */
    fun musicJson(title: String, artist: String, album: String): JSONObject =
        JSONObject()
            .put("msg_id", 27)
            .put("func", "MUSIC")
            .put("act", "ret_msg")
            .put("title", title)
            .put("author", artist)
            .put("album", album)
            .put("lyrics", "")

    fun tbtJson(
        icon: Int,
        road: String,
        distanceToStepMeters: Int,
        remainingMeters: Int,
        remainingSeconds: Int,
        totalMeters: Int,
    ): JSONObject {
        val eta = System.currentTimeMillis() / 1000 + remainingSeconds
        val rate = if (totalMeters > 0) {
            ((totalMeters - remainingMeters) * 100 / totalMeters).coerceIn(0, 100)
        } else 0
        return JSONObject()
            .put("msg_id", 27)
            .put("func", "NAVI")
            .put("act", 3)
            .put("icon", icon)
            .put("next_road", road)
            .put("cur_retain_distance", distanceToStepMeters.toString())
            .put("cur_unittype", 0)
            .put("path_retain_distance", (remainingMeters / 1000).toString())
            .put("path_cur_unittype", 1)
            .put("cur_retain_time", remainingSeconds)
            .put("remain_time", eta)
            .put("retain_rate", rate)
    }

    /**
     * Google maneuver ints (the SDK's `turnbyturn.model.Maneuver` constants, read by
     * [es.penlopjo.kovenav.nav.StepsDataService]) to Kove HUD icon ids.
     *
     * The Kove icon numbering is not published, so the ids here are the KoveMirror
     * guess kept in one place: the field log prints `maneuver=N → icono Kove M` so the
     * table can be tuned against the bike without a PC.
     */
    fun koveIcon(maneuver: Int): Int = when (maneuver) {
        // straight, depart, name change, unspecified ramp, ferry: nothing to draw
        0, 1, 5, 16, 21, 32, 63, 64, 65 -> 0
        // destination (left/right/straight)
        2, 3, 4 -> 11
        // hard left family: turn, keep left, sharp left, merge/fork left, ramp left
        6, 8, 12, 17, 19, 22, 24, 33, 35 -> 1
        // hard right family
        7, 9, 13, 18, 20, 23, 25, 34, 36 -> 2
        // slight left
        10, 26, 37 -> 3
        // slight right
        11, 27, 38 -> 4
        // u-turns (clockwise and counter-clockwise, on/off ramp variants)
        14, 15, 30, 31, 41, 42 -> 7
        // roundabouts: all clockwise / counter-clockwise exit variants
        in 43..62 -> 8
        else -> 0
    }
}
