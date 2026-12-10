package es.penlopjo.kovenav.mirror

import es.penlopjo.kovenav.mirror.AutoProtoEncoder.blob
import es.penlopjo.kovenav.mirror.AutoProtoEncoder.join
import es.penlopjo.kovenav.mirror.AutoProtoEncoder.number

/**
 * The input door of the standalone session: one Android Auto key event on the wire.
 *
 * The shape is the one Open Headunit sends to the same family of servers, confirmed
 * against its bundled proto (`Input$InputReport`, `Input$KeyEvent`, `Input$Key`) and
 * its sender (`c91`): an `InputReport` carrying the timestamp (field 1, varint) and
 * one `KeyEvent` (field 4) with a single `Key` (keycode field 1, down field 2,
 * metastate field 3, longpress field 4) inside the repeated keys list (field 1).
 * Open Headunit sets metastate and longpress to 0 on every event; so does this door.
 *
 * The keycodes are **Android keycodes passed through untouched** -- the values Open
 * Headunit accepts and forwards to the server (its supported list carries 19/20/21/
 * 22/23, 66, 3, 4, 85 ...), which the phone maps from the event source. Nothing here
 * is invented: the map is the handlebar remote's four keys and the d-pad/home/back
 * keycodes a head unit is allowed to send.
 *
 * The message id of the event on the wire is `0x8001` (`Input.MsgType.EVENT`), on the
 * input channel -- channel 1, the channel the binding request arrived on in the
 * observed session ([AutoSessionChannels]).
 */
internal object AutoInputKeys {
    /** Android keycode of the back key: the handlebar ESC. */
    const val HOME = 3
    const val BACK = 4

    /** Android keycode of the d-pad up: the handlebar UP. */
    const val DPAD_UP = 19

    /** Android keycode of the d-pad down: the handlebar DOWN. */
    const val DPAD_DOWN = 20

    /** Android keycode of the d-pad center: the handlebar ENTER. */
    const val DPAD_CENTER = 23

    const val ROTARY_CONTROLLER = 65536

    /** `PointerAction.DOWN`: el dedo toca la pantalla. */
    const val TOUCH_DOWN = 0

    /** `PointerAction.UP`: el dedo deja la pantalla. */
    const val TOUCH_UP = 1

    /** `PointerAction.MOVE`: el dedo desliza sobre la pantalla (el swipe de listas). */
    const val TOUCH_MOVE = 2

    /**
     * The keycodes the head unit declares in its input source service and accepts
     * bindings for: home (3) and back (4) as announced in the bench session, plus the
     * d-pad keys the handlebar remote drives. One list, two readers: the announcement
     * ([AutoCapabilities]) and the binding guard ([AutoSessionChannels]).
     */
    val SUPPORTED = setOf(3L, BACK.toLong(), DPAD_UP.toLong(), DPAD_DOWN.toLong(), DPAD_CENTER.toLong(), ROTARY_CONTROLLER.toLong())

    fun rotaryEvent(delta: Int, timestampMillis: Long): ByteArray {
        require(delta == -1 || delta == 1) { "Expected one rotary step" }
        val step = join(number(1, ROTARY_CONTROLLER.toLong()), AutoProtoEncoder.signedInt32(2, delta))
        return join(number(1, timestampMillis), blob(6, blob(1, step)))
    }

    /**
     * One `InputReport` with a single key press or release: the bytes the server reads
     * on message id `0x8001`. [timestampMillis] is a monotonic clock value (the link
     * passes `SystemClock.elapsedRealtime`, as the reference client does); the tests
     * pass a fixed one.
     */
    fun keyEvent(keycode: Int, down: Boolean, timestampMillis: Long): ByteArray =
        keyEvent(keycode, down, timestampMillis, 0)

    /**
     * La misma tecla con `disp_channel_id` (campo 2) escrito. El diagnosis de campo
     * 2026-12-07: la tecla que gearhead inyecta lleva `displayId=-1` y cae en la
     * ventana con foco del display 0 (la barra), no en el contenido, que vive en un
     * display virtual; este campo es el único enderezo que el informe ofrece y el
     * experimento de la puerta DEBUG_TFT_KEY prueba si enruta la tecla a otro
     * destino. Con 0 el byte no sale: el informe de referencia de OHU no lo lleva.
     */
    fun keyEvent(keycode: Int, down: Boolean, timestampMillis: Long, dispChannelId: Int): ByteArray {
        val key = join(
            number(1, keycode.toLong()),
            number(2, if (down) 1 else 0),
            number(3, 0),
            number(4, 0),
        )
        val keyEvent = blob(1, key)
        val disp = if (dispChannelId != 0) number(2, dispChannelId.toLong()) else byteArrayOf()
        return join(number(1, timestampMillis), disp, blob(4, keyEvent))
    }

    /**
     * One `InputReport` with a single touch action on a single pointer, the shape the
     * Open Headunit proto declares (`Input$TouchEvent`: `pointer_data` field 1 repeated
     * `Pointer { x=1, y=2, pointer_id=3 }`, `action_index` field 2, `action` field 3).
     * A tap is two reports, DOWN then UP, on the same id `0x8001` and channel 1 as the
     * key event (field 3 of the report, the key travels on field 4). This is the door
     * of the d-pad diagnosis of 2026-12-07: the keys reach the server and the projected
     * content does not navigate them (field 16:27), so the touch path is the next
     * candidate; no byte here is invented, only the field numbers of the reference proto.
     */
    fun touchEvent(x: Int, y: Int, action: Int, timestampMillis: Long): ByteArray {
        val pointer = join(
            number(1, x.toLong()),
            number(2, y.toLong()),
            number(3, 0), // pointer_id 0: un solo dedo
        )
        val touch = join(
            blob(1, pointer), // pointer_data
            number(2, 0), // action_index: el único puntero
            number(3, action.toLong()),
        )
        return join(number(1, timestampMillis), blob(3, touch))
    }
}