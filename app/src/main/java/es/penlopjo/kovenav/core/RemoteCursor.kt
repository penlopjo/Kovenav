package es.penlopjo.kovenav.core

/**
 * El cursor del mando sobre el frame de Android Auto (banco 2026-12-07, commit del modo cursor).
 *
 * El contenido proyectado no recibe teclas (veredicto de banco: ni DPAD ni ningún
 * `disp_channel_id` lo navegan), pero sí recibe toques. El cursor no intenta que el
 * contenido lo «vea»: las superficies que pintan el frame (la preview de banco y el
 * pintado de la TFT) dibujan este punto encima del vídeo, y `●` envía un **toque en
 * las coordenadas del cursor** por la puerta que ya está verificada del enlace.
 *
 * Las coordenadas son del **frame decodificado** (720×1280), no de la pantalla: el
 * pintado estira el frame a su superficie y el cursor viaja con él. La regla de estado
 * vive aquí, no en una superficie (regla dura 3 de AGENTS.md).
 */
object RemoteCursor {
    /** Frame decodificado de Android Auto. */
    const val FRAME_W = 720
    const val FRAME_H = 1280

    /** Paso de un clic, en px de frame: un dedo de TFT a la escala del rider. */
    const val STEP = 40

    /** El enlace lo reporta mientras hay frame proyectado al que apuntar. */
    @Volatile var available = false
        private set

    @Volatile var active = false

    @Volatile var x = FRAME_W / 2
    @Volatile var y = FRAME_H / 2

    fun setAvailable(v: Boolean) {
        available = v
        if (!v) active = false
    }

    /** `● larga` entra y sale; al entrar el cursor vuelve al centro del frame. */
    fun toggle(): Boolean {
        if (!available) return false
        active = !active
        if (active) {
            x = FRAME_W / 2
            y = FRAME_H / 2
        }
        return active
    }

    fun move(dx: Int, dy: Int) {
        if (!active) return
        x = (x + dx * STEP).coerceIn(0, FRAME_W - 1)
        y = (y + dy * STEP).coerceIn(0, FRAME_H - 1)
    }
}