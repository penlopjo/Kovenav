package es.penlopjo.kovenav.core

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager

/**
 * **La batería del teléfono para la carta de telemetría** (A35, la petición del rider del 2026-11-27).
 *
 * Android la da **sin permiso**: `ACTION_BATTERY_CHANGED` es un sticky broadcast, y `BatteryManager.EXTRA_LEVEL`
 * + `EXTRA_SCALE` dan el 0..100. El registro vive una vez en el proceso (`MainActivity` lo abre al arrancar),
 * y la lectura cae en `KoveState.batteryPct`, el Flow que las dos superficies pintan (`ui/PhoneMapScreen.kt` y
 * `TftPanelRender.renderTelemetry`).
 *
 * La línea de log es la lectura que la carta pinta, una por cambio de valor (norma dura 5: una puerta sin
 * línea no se comprueba en campo). Un temblor de 1 % repinta la fila `Bat`, y `PanelLayers` paga solo la
 * sección `telemetría`.
 *
 * **La autonomía y los litros de la moto no tienen fuente** (medido en el código el 2026-11-27): `BleClient`
 * solo trae las teclas del manillar, y el puerto `KoveProtocol.PORT_CONTROL = 17818` solo se usa para espejo y
 * HUD. Las dos filas se pintan `sin dato` hasta que **A35** cace la telemetría de la cabecera
 * (`docs/tft-feed.md` § *telemetría*).
 */
object BatteryReader {

    private var receiver: BroadcastReceiver? = null

    /** One receiver for the whole process, opened at startup. */
    fun start(context: Context) {
        if (receiver != null) return
        receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) = publish(intent)
        }
        runCatching {
            // **`ACTION_BATTERY_CHANGED` es un sticky broadcast, y `registerReceiver` devuelve la última
            // entrega**: si solo se publica en el `onReceive`, la carta entra en `Bat - %` y la batería solo
            // aparece cuando el valor cambia (medido por el rider el 2026-11-27: todas las filas salían sin
            // dato). La lectura se publica **en el registro**, y el `onReceive` mantiene la fila viva.
            val sticky = context.registerReceiver(receiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            if (sticky != null) publish(sticky)
        }
    }

    fun stop(context: Context) {
        val r = receiver ?: return
        receiver = null
        runCatching { context.unregisterReceiver(r) }
    }

    /** The publish: `null` when the extras are missing (a device that answers without level/scale). */
    fun publish(intent: Intent) {
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        if (level < 0 || scale <= 0) return
        val pct = (level * 100) / scale
        if (KoveState.batteryPct.value == pct) return
        KoveState.batteryPct.value = pct
        KoveLog.add("telemetría", "batería ${Telemetry.pctLabel(pct)}")
    }
}
