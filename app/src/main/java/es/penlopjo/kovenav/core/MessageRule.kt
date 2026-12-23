package es.penlopjo.kovenav.core

/**
 * Remitente de mensajes en la TFT (Todo T2.5): la regla pura que decide qué notificación
 * se convierte en una línea «remitente → TFT». El protocolo (`KoveProtocol`) no tiene tipo
 * de mensaje, así que la primera vía reutiliza el popup de llamada (`callJson(remitente,
 * "Mensaje")`); si el campo prueba que la TFT lo muestra como llamada y molesta, el panel
 * pintado lleva banner propio (receta C).
 *
 * Lo que la regla **nunca** hace: leer el texto del mensaje. [Candidate] no tiene campo
 * para él — el listener sólo lee el título (el remitente) —, así que la regla no puede
 * filtrar lo que no recibe. Decisión del rider D4: sólo WhatsApp, Telegram y la app de SMS
 * por defecto, y sólo el remitente.
 */
object MessageRule {

    /** Espejo de `android.app.Notification.CATEGORY_MESSAGE`; duplicada como constante para
     *  que `core/` siga sin Android (la cadena de la plataforma está congelada). */
    const val CATEGORY_MESSAGE = "message"

    /** Apps cuyos mensajes se muestran. El listener suma la app de SMS por defecto
     *  (`Telephony.Sms.getDefaultSmsPackage`). */
    val ALLOWED_APPS = setOf("com.whatsapp", "org.telegram.messenger")

    /** El mismo remitente no se repite en la TFT dentro de esta ventana. */
    const val REPEAT_WINDOW_MS = 60_000L

    /**
     * Lo que el listener lee de una notificación: paquete, categoría, banderas de grupo y
     * de permanente, y el remitente (el título). Sin texto del mensaje — ése es el punto.
     */
    data class Candidate(
        val pkg: String,
        val category: String?,
        val isGroupSummary: Boolean,
        val isOngoing: Boolean,
        val sender: String,
    )

    /** El último remitente mostrado y cuándo: el listener lo guarda entre notificaciones
     *  para honrar [REPEAT_WINDOW_MS]. */
    data class LastShown(val sender: String, val atMs: Long)

    /** `true` = muestra [Candidate.sender] en la TFT. */
    fun shouldShow(c: Candidate, allowed: Set<String>, nowMs: Long, last: LastShown?): Boolean {
        if (c.category != CATEGORY_MESSAGE) return false
        if (c.isGroupSummary || c.isOngoing) return false
        if (c.sender.isEmpty()) return false
        if (c.pkg !in allowed) return false
        if (last != null && last.sender == c.sender) {
            val elapsed = nowMs - last.atMs
            if (elapsed >= 0 && elapsed < REPEAT_WINDOW_MS) return false
        }
        return true
    }
}