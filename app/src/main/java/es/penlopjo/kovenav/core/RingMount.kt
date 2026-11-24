package es.penlopjo.kovenav.core

/**
 * Who owns a control on the ring (rule 2, one surface, one key, one ring).
 *
 * The ring gates ask a question with two legal answers, and the field showed that a layout cannot
 * answer them:
 *
 * - **the phone window**: the control lives in a window, `isAttachedToWindow` is true, and Android
 *   answers for it. This is the phone's map screen and `TftWindow` (the display window of the
 *   mirror).
 * - **the paint-path tree**: `TftPaintPanel` keeps the view tree in the service, **without a window**
 *   (the frame source draws it into a bitmap). Measured on 2026-11-24: with the panel mounted,
 *   `isAttachedToWindow` is false for every control, so `syncRing` unregistered every key
 *   (`mando: modo UI: pantalla de la moto no registra controles en pantalla`,
 *   `tmp/field/2026-11-24-burst-no-ui-ring/logs/kovenav.log`) and `paintRing` returned before the
 *   ring was drawn. The rider read *no se marcan los iconos activos en modo UI*.
 *
 * The mounted tree is therefore the state, not the window: a control is on the ring when the tree it
 * lives in is mounted **and** the control is visible. A tree that is not mounted and a control that is
 * not visible are not on the ring, and `●` has no key to press.
 *
 * The flag is written by the doors that mount and close the tree (`TftPaintPanel`), never by a layout.
 */
object RingMount {

    /** A control is on the ring when its tree is mounted (window or paint-path tree) and it is visible.
     *  A `GONE` container draws nothing, so its control is not on the screen and cannot be ringed. */
    fun mounted(attached: Boolean, treeLive: Boolean, visible: Boolean): Boolean =
        (attached || treeLive) && visible
}
