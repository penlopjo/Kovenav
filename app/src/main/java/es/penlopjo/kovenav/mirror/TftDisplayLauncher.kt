package es.penlopjo.kovenav.mirror

import android.app.Activity
import android.content.Context
import android.content.Intent
import es.penlopjo.kovenav.core.KoveLog

/**
 * Starts the TFT shell on the phone's screen. The map itself is shown by
 * [TftPresentation] on the virtual display the app owns.
 *
 * Launching directly on the virtual display (`ActivityOptions.setLaunchDisplayId`)
 * is not available to a normal app: it needs privileged permissions, and Xiaomi /
 * Android 16 rejects it ("Permission Denial … with launchDisplayId=91", captured in
 * the app log). So the activity runs on the default display as a thin shell and the
 * navigation panel is an overlay window on the TFT display.
 */
object TftDisplayLauncher {

    fun launch(context: Context, activity: Class<out Activity>) {
        val intent = Intent(context, activity).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_MULTIPLE_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP,
            )
        }
        try {
            context.startActivity(intent)
            KoveLog.add("Mirror: ${activity.simpleName} lanzado como shell de la TFT")
        } catch (e: Exception) {
            KoveLog.add("Mirror: launch falló: ${e.message}")
        }
    }

    /** Close the shell when mirroring stops. */
    fun finish(context: Context, activity: Class<out Activity>, action: String) {
        val intent = Intent(context, activity).apply {
            this.action = action
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(intent)
        } catch (e: Exception) {
            KoveLog.add("Mirror: cerrar shell falló: ${e.message}")
        }
    }
}
