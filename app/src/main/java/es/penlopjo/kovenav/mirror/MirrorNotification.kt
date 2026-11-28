package es.penlopjo.kovenav.mirror

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.ServiceInfo
import es.penlopjo.kovenav.MainActivity

/**
 * **La puerta de primer plano y su aviso, solos.** Sale de `MirrorService.kt` por la regla dura 9 de
 * AGENTS.md: el tipo que el servicio pide al sistema y el aviso que el rider ve en la cortina son una sola
 * responsabilidad, y las dos acciones del aviso (parar el mirroring, compartir el registro) se leen aquí.
 *
 * **La regla que se conserva:** el tipo de primer plano es el subconjunto que el arranque realmente tiene.
 * **La ruta pintada pide `connectedDevice + location`** (la ruta del bolsillo, sin proyección), y
 * `mediaProjection` entra **sólo** con el consentimiento de captura del rider: un arranque sin consentimiento
 * no pide una proyección que no puede respaldar. El manifiesto declara los tres tipos.
 */
    /** The FGS types the service asks the system for: **the paint path is connectedDevice + location**
     *  (the pocket path, no projection), and `mediaProjection` enters only with the rider's capture
     *  consent. The manifest keeps the three types declared; the runtime type is the subset the start
     *  really has, so a start without consent never asks for a projection it cannot back. */
/** The FGS types the service asks the system for: **the paint path is connectedDevice + location**
 *  (the pocket path, no projection), and `mediaProjection` enters only with the rider's capture
 *  consent. The manifest keeps the three types declared; the runtime type is the subset the start
 *  really has, so a start without consent never asks for a projection it cannot back. */
internal fun MirrorService.fgsType(withConsent: Boolean): Int {
    var t = ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE or
        ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
    if (withConsent) t = t or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
    return t
}

internal fun MirrorService.fgsTypeName(type: Int): String {
    val names = mutableListOf<String>()
    if (type and ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE != 0) names += "connectedDevice"
    if (type and ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION != 0) names += "location"
    if (type and ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION != 0) names += "mediaProjection"
    return if (names.isEmpty()) "none" else names.joinToString("+")
}
// ---------------- Notification ----------------

internal fun MirrorService.createChannel() {
    val channel = NotificationChannel(
        MirrorService.CHANNEL_ID,
        "KoveNav mirroring",
        NotificationManager.IMPORTANCE_LOW,
    ).apply {
        description = "Mirroring to the Kove 800X TFT"
        setShowBadge(false)
    }
    getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
}

internal fun MirrorService.buildNotification(): Notification {
    val intent = Intent(this, MainActivity::class.java)
    val pending = android.app.PendingIntent.getActivity(
        this, 0, intent,
        android.app.PendingIntent.FLAG_UPDATE_CURRENT or
            android.app.PendingIntent.FLAG_IMMUTABLE,
    )
    // Field actions: stop mirroring from the shade, and share the log for diagnosis
    // without plugging the phone into a PC.
    val stop = android.app.PendingIntent.getService(
        this, 1, Intent(this, MirrorService::class.java).apply { action = MirrorService.ACTION_STOP },
        android.app.PendingIntent.FLAG_UPDATE_CURRENT or
            android.app.PendingIntent.FLAG_IMMUTABLE,
    )
    val share = android.app.PendingIntent.getActivity(
        this, 2, Intent(this, MainActivity::class.java).apply { action = MirrorService.ACTION_SHARE },
        android.app.PendingIntent.FLAG_UPDATE_CURRENT or
            android.app.PendingIntent.FLAG_IMMUTABLE,
    )
    return Notification.Builder(this, MirrorService.CHANNEL_ID)
        .setContentTitle("KoveNav")
        .setContentText("Conectado a la Kove 800X")
        .setSmallIcon(android.R.drawable.ic_dialog_info)
        .setContentIntent(pending)
        .addAction(android.R.drawable.ic_media_pause, "Parar mirroring", stop)
        .addAction(android.R.drawable.ic_menu_share, "Compartir registro", share)
        .setOngoing(true)
        .build()
}
