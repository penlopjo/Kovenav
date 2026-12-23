package es.penlopjo.kovenav.kove

import android.app.Notification
import android.provider.Telephony
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveRuntime
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.MessageRule

/**
 * Shows the incoming call and the message senders on the Kove dash.
 *
 * **Calls**: Android only gives the caller number to the default dialer app, so KoveNav
 * reads the dialer's ringing notification instead: the notification title is the contact name
 * (or the number), which is exactly what the dash popup needs.
 *
 * **Messages** (Todo T2.5): with the rider's Ajustes switch on
 * (`KoveState.messageSenderEnabled`), messages from the allowed apps (WhatsApp, Telegram, the
 * default SMS app) show the **sender** on the TFT through the call popup
 * (`callJson(sender, "Mensaje")` — the protocol has no message type). The message text is
 * never read, logged or sent: only the title. The decision lives in `MessageRule` (core);
 * here the glue wires the default SMS app and the 60 s window.
 *
 * The rider grants "notification access" once in the system page (the app has a button
 * that opens it). Without it, mirroring and navigation keep working.
 */
class KoveNotificationListener : NotificationListenerService() {

    private companion object {
        /** The last sender shown and when (the 60 s window, Todo T2.5). In the companion so it
         *  survives the listener being recreated inside the process. */
        @Volatile
        private var lastShown: MessageRule.LastShown? = null
    }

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
        if (pkg.contains("dialer") || pkg.contains("phone") || pkg.contains("telephony")) {
            onCallPosted(sbn)
        } else {
            onMessagePosted(sbn)
        }
    }

    /** The dialer's ringing notification: title is the caller, text the number. */
    private fun onCallPosted(sbn: StatusBarNotification) {
        val extras = sbn.notification.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        if (title.isEmpty() && text.isEmpty()) return
        val name = title.ifEmpty { text }
        val number = text.ifEmpty { title }
        KoveState.incomingCall.value = "$name · $number"
        KoveLog.add("llamada", "$name · $number → TFT")
        KoveRuntime.ble?.sendJson(KoveProtocol.callJson(name, number))
    }

    /** Message sender (Todo T2.5): only the sender, never the message text — only the title is
     *  read. The first way reuses the call popup: the protocol has no message type. If the
     *  field proves the TFT shows it as a call and it bothers the rider, the painted panel gets
     *  its own banner (recipe C). */
    private fun onMessagePosted(sbn: StatusBarNotification) {
        if (!KoveState.messageSenderEnabled.value) return
        val extras = sbn.notification.extras ?: return
        val sender = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        if (sender.isEmpty()) return
        val flags = sbn.notification.flags
        val candidate = MessageRule.Candidate(
            pkg = sbn.packageName.orEmpty(),
            category = sbn.notification.category,
            isGroupSummary = flags and Notification.FLAG_GROUP_SUMMARY != 0,
            isOngoing = flags and Notification.FLAG_ONGOING_EVENT != 0,
            sender = sender,
        )
        val now = System.currentTimeMillis()
        if (!MessageRule.shouldShow(candidate, allowedApps(), now, lastShown)) return
        lastShown = MessageRule.LastShown(sender, now)
        KoveLog.add("mensaje", "$sender → TFT")
        KoveRuntime.ble?.sendJson(KoveProtocol.callJson(sender, "Mensaje"))
    }

    /** Allowed apps: WhatsApp and Telegram (`MessageRule.ALLOWED_APPS`) plus the default SMS
     *  app (`Telephony.Sms.getDefaultSmsPackage`). If the system does not answer, the two
     *  remain. */
    private fun allowedApps(): Set<String> {
        val sms = runCatching { Telephony.Sms.getDefaultSmsPackage(this) }.getOrNull()
        return if (sms.isNullOrEmpty()) MessageRule.ALLOWED_APPS else MessageRule.ALLOWED_APPS + sms
    }
}