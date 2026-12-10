package es.penlopjo.kovenav.mirror

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test

/** The key event bytes against the reference shape Open Headunit sends to the same server. */
class AutoInputKeysTest {
    @Test
    fun press_is_the_reference_bytes() {
        // InputReport { timestamp=1234 (field 1, varint), key_event=KeyEvent { keys=[Key {
        // keycode=23, down=1, metastate=0, longpress=0 }] } } -- the c91 shape, byte for byte.
        assertArrayEquals(
            byteArrayOf(
                0x08, 0xD2.toByte(), 0x09, // timestamp 1234
                0x22, 0x0A, // key_event: field 4, 10 bytes
                0x0A, 0x08, // keys: field 1, 8 bytes
                0x08, 0x17, // keycode 23 (DPAD_CENTER)
                0x10, 0x01, // down
                0x18, 0x00, // metastate 0
                0x20, 0x00, // longpress 0
            ),
            AutoInputKeys.keyEvent(AutoInputKeys.DPAD_CENTER, true, 1234),
        )
    }

    @Test
    fun release_carries_down_zero() {
        assertArrayEquals(
            byteArrayOf(
                0x08, 0x01, // timestamp 1
                0x22, 0x0A,
                0x0A, 0x08,
                0x08, 0x04, // keycode 4 (BACK)
                0x10, 0x00, // down = 0: the synthesized release
                0x18, 0x00,
                0x20, 0x00,
            ),
            AutoInputKeys.keyEvent(AutoInputKeys.BACK, false, 1),
        )
    }

    @Test
    fun supported_codes_are_the_declared_and_bound_set() {
        // One list feeds the announcement and the binding guard: home, back and the d-pad.
        assertEquals(setOf(3L, 4L, 19L, 20L, 23L, 65536L), AutoInputKeys.SUPPORTED)
        assertTrue(AutoInputKeys.SUPPORTED.contains(AutoInputKeys.BACK.toLong()))
        assertTrue(AutoInputKeys.SUPPORTED.contains(AutoInputKeys.DPAD_UP.toLong()))
        assertTrue(AutoInputKeys.SUPPORTED.contains(AutoInputKeys.DPAD_DOWN.toLong()))
        assertTrue(AutoInputKeys.SUPPORTED.contains(AutoInputKeys.DPAD_CENTER.toLong()))
    }

    @Test
    fun rotary_encodes_signed_steps_on_relative_input_field() {
        assertArrayEquals(
            byteArrayOf(8, 1, 0x32, 0x08, 0x0a, 0x06, 0x08, 0x80.toByte(), 0x80.toByte(), 0x04, 0x10, 0x01),
            AutoInputKeys.rotaryEvent(1, 1),
        )
        assertArrayEquals(
            byteArrayOf(
                8, 1, 0x32, 0x11, 0x0a, 0x0f, 0x08, 0x80.toByte(), 0x80.toByte(), 0x04, 0x10,
                0xff.toByte(), 0xff.toByte(), 0xff.toByte(), 0xff.toByte(), 0xff.toByte(),
                0xff.toByte(), 0xff.toByte(), 0xff.toByte(), 0xff.toByte(), 0x01,
            ),
            AutoInputKeys.rotaryEvent(-1, 1),
        )
        assertThrows(IllegalArgumentException::class.java) { AutoInputKeys.rotaryEvent(0, 1) }
    }

    @Test
    fun key_event_with_disp_channel_writes_field_two() {
        // El experimento de enderezo: timestamp (1), disp_channel_id (2) = 2, key_event (4).
        // Con canal 0 el byte no sale y los bytes son los de referencia de siempre.
        assertArrayEquals(
            byteArrayOf(
                0x08, 0x01, // timestamp 1
                0x10, 0x02, // disp_channel_id 2 (field 2, varint)
                0x22, 0x0A,
                0x0A, 0x08,
                0x08, 0x13, // keycode 19
                0x10, 0x01,
                0x18, 0x00,
                0x20, 0x00,
            ),
            AutoInputKeys.keyEvent(19, true, 1, 2),
        )
        assertArrayEquals(
            AutoInputKeys.keyEvent(19, true, 1),
            AutoInputKeys.keyEvent(19, true, 1, 0),
        )
    }

    @Test
    fun touch_down_is_the_reference_shape() {
        // InputReport { timestamp=7 (field 1), touch_event=TouchEvent { pointer_data=[Pointer {
        // x=100, y=200, pointer_id=0 }], action_index=0, action=0 (DOWN) } } -- field 3 del
        // informe, el mismo 0x8001 del evento de tecla. Longitudes incluidas: el blob interno
        // del puntero mide 7 y el TouchEvent 13 (la lección del 0x0A).
        assertArrayEquals(
            byteArrayOf(
                0x08, 0x07, // timestamp 7
                0x1A, 0x0D, // touch_event: field 3, 13 bytes
                0x0A, 0x07, // pointer_data: field 1, 7 bytes
                0x08, 0x64, // x 100
                0x10, 0xC8.toByte(), 0x01, // y 200
                0x18, 0x00, // pointer_id 0
                0x10, 0x00, // action_index 0
                0x18, 0x00, // action: DOWN
            ),
            AutoInputKeys.touchEvent(100, 200, AutoInputKeys.TOUCH_DOWN, 7),
        )
    }

    @Test
    fun touch_up_carries_action_one() {
        val bytes = AutoInputKeys.touchEvent(0, 0, AutoInputKeys.TOUCH_UP, 1)
        // Último campo del TouchEvent: action=1 (UP). El blob completo: 0x1A 0x0C + 12.
        assertArrayEquals(
            byteArrayOf(
                0x08, 0x01,
                0x1A, 0x0C,
                0x0A, 0x06,
                0x08, 0x00,
                0x10, 0x00,
                0x18, 0x00,
                0x10, 0x00,
                0x18, 0x01,
            ),
            bytes,
        )
    }
}