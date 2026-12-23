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
 * **La autonomía, los litros y el odómetro de la moto llegan de la cabecera** (Todo T2.4): `BleClient`
 * parsea el `msg_id` 10 (`parseTelemetry`) y lo publica en `KoveState.bike`. Medido en campo (412 muestras):
 * `tire_pressure` y `remaining_oil` llegan a 0, así que `Comb` pinta lo que llega y la fila de presión solo
 * existe si llega > 0 (`Telemetry.tireLine`); el odómetro pinta la fila `Odo` (apagada por defecto) con la
 * puerta de unidad de T0.6. Detalle: `docs/tft-feed.md` § *telemetría*.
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
