package es.penlopjo.kovenav.kove

import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanResult
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Receives background BLE scan results registered via [PendingIntent] when
 * [BleAutoConnect] is enabled, waking KoveNav even when the app is closed.
 */
class BleAutoConnectReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != BleAutoConnect.ACTION_BLE_FOUND) return
        @Suppress("DEPRECATION")
        val results = intent.getParcelableArrayListExtra<ScanResult>(
            BluetoothLeScanner.EXTRA_LIST_SCAN_RESULT,
        ).orEmpty()
        BleAutoConnect.onBackgroundScanResults(context.applicationContext, results)
    }
}
