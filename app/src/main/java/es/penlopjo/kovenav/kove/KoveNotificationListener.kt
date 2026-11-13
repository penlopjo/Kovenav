package es.penlopjo.kovenav.kove

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveRuntime
import es.penlopjo.kovenav.core.KoveState

/**
 * Shows the incoming call on the Kove dash. Android only gives the caller number to
 * the default dialer app, so KoveNav reads the dialer's ringing notification instead:
 * the notification title is the contact name (or the number), which is exactly what
 * the dash popup needs.
 *
 * The rider grants "notification access" once in the system page (the app has a button
 * that opens it). Without it, mirroring and navigation keep working.
 */
class KoveNotificationListener : NotificationListenerService() {

    override fun onListenerConnected() {
        KoveState.notificationAccessGranted.value = true
        KoveLog.add("llamada", "acceso a notificaciones concedido")
    }

    override fun onListenerDisconnected() {
        KoveState.notificationAccessGranted.value = false
        KoveLog.add("llamada", "acceso a notificaciones perdido")
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null || !KoveState.mirroring.value) return
        val pkg = sbn.packageName ?: return
        if (!pkg.contains("dialer") && !pkg.contains("phone") && !pkg.contains("telephony")) return
        val extras = sbn.notification.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        if (title.isEmpty() && text.isEmpty()) return
        // The dialer's ringing notification: title is the caller, text the number.
        val name = title.ifEmpty { text }
        val number = text.ifEmpty { title }
        KoveState.incomingCall.value = "$name · $number"
        KoveLog.add("llamada", "$name · $number → TFT")
        KoveRuntime.ble?.sendJson(KoveProtocol.callJson(name, number))
    }
}
