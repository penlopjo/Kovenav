package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.MessageRule
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Todo T2.5: la regla del remitente de mensajes en la TFT (parte pura). El cableado Android
 *  (el listener de notificaciones, la app de SMS por defecto, el `sendJson`) se ve en campo;
 *  aquí se fija la regla: sólo categoría mensaje, sin resúmenes de grupo ni permanentes, sólo
 *  las apps permitidas, y el mismo remitente como máximo una vez por ventana de 60 s. */
class MessageRuleTest {

    private val allowed = MessageRule.ALLOWED_APPS + "com.android.messaging"

    private fun candidate(
        pkg: String = "com.whatsapp",
        category: String? = MessageRule.CATEGORY_MESSAGE,
        group: Boolean = false,
        ongoing: Boolean = false,
        sender: String = "Ana",
    ) = MessageRule.Candidate(pkg, category, group, ongoing, sender)

    @Test
    fun `only the message category passes`() {
        assertTrue(MessageRule.shouldShow(candidate(), allowed, 0, null))
        assertFalse(MessageRule.shouldShow(candidate(category = "msg_call"), allowed, 0, null))
        assertFalse(MessageRule.shouldShow(candidate(category = "msg_email"), allowed, 0, null))
        assertFalse(MessageRule.shouldShow(candidate(category = null), allowed, 0, null))
    }

    @Test
    fun `group summaries and ongoing notifications never pass`() {
        assertFalse(MessageRule.shouldShow(candidate(group = true), allowed, 0, null))
        assertFalse(MessageRule.shouldShow(candidate(ongoing = true), allowed, 0, null))
    }

    @Test
    fun `the allowed list decides the app`() {
        assertTrue(MessageRule.shouldShow(candidate(pkg = "org.telegram.messenger"), allowed, 0, null))
        assertTrue(MessageRule.shouldShow(candidate(pkg = "com.android.messaging"), allowed, 0, null))
        assertFalse(MessageRule.shouldShow(candidate(pkg = "com.instagram.android"), allowed, 0, null))
    }

    @Test
    fun `the same sender is shown once per window`() {
        val last = MessageRule.LastShown("Ana", 1_000)
        assertFalse(MessageRule.shouldShow(candidate(sender = "Ana"), allowed, 60_999, last))
        assertTrue(MessageRule.shouldShow(candidate(sender = "Ana"), allowed, 61_000, last))
        assertTrue(MessageRule.shouldShow(candidate(sender = "Bea"), allowed, 1_500, last))
    }

    @Test
    fun `a clock that goes backwards does not block forever`() {
        val last = MessageRule.LastShown("Ana", 10_000)
        assertTrue(MessageRule.shouldShow(candidate(sender = "Ana"), allowed, 5_000, last))
    }

    @Test
    fun `an empty sender is not shown`() {
        assertFalse(MessageRule.shouldShow(candidate(sender = ""), allowed, 0, null))
    }
}