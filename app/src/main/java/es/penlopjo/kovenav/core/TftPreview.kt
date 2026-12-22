package es.penlopjo.kovenav.core

import android.graphics.Bitmap
import androidx.core.graphics.scale

/**
 * The phone preview of the frame the service paints for the Kove.
 *
 * Awake, the Kove shows the **mirrored phone screen**, so the phone screen is already the preview of the
 * awake path, and the preview box must not paint a second map: what the phone must show is the **paint
 * path** (the phone asleep, the pocket path), which is the frame the encoder receives, and the only frame
 * the rider cannot see from the pocket. The box shows the same source the encoder gets: the composed
 * `Bitmap` of the paint loop, not a re-render.
 *
 * Publishing a frame to the UI is a copy, so the gate is the rule, and the rule is the cost:
 *
 * - publish **only when the rider opened the preview** (the asleep pocket path must not pay a copy in the
 *   pocket, with the phone in the pocket and the battery of the bike feeding the app);
 * - publish **every `BEATS` frames**, not every frame: the paint loop runs at 30 fps (33 ms), a preview
 *   at 3 fps answers the same question the rider asks («what is the bike screen showing now», a pan, a
 *   panel, a tile screen) and pays ten times less;
 * - publish **half the size**: the Kove canvas is 600x1024, the preview box is a phone card, and the
 *   aspect is what the rider reads (the letterbox of the Kove, the panel at the top, the ring). A copy of
 *   300x512 is 153.600 px, not 614.400.
 *
 * The status line is the same string the field log prints (`tools/fps.ps1` / `tools/bench.ps1` read it),
 * so the phone shows the numbers the log has: `conexiones`, `cola`, `pintadas`, `z`, `capa`, `última red`.
 */
object TftPreview {
    /** 30 fps, one preview beat every 10 frames: ~330 ms. */
    const val BEATS = 10

    /** The publish rule, as a function: the phone must not pay a copy in the pocket path. */
    fun publish(previewOn: Boolean, frames: Long): Boolean = previewOn && frames % BEATS == 0L

    /** The copy that goes to the UI (the encoder bitmap is not mutated). */
    fun copyForUi(bmp: Bitmap): Bitmap = bmp.scale(bmp.width / 2, bmp.height / 2, filter = false)

    /** The Kove canvas ratio, the number the preview box is drawn with (600x1024). */
    const val ASPECT = 600f / 1024f
}
