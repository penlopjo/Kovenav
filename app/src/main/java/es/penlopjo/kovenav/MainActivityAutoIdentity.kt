package es.penlopjo.kovenav

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.security.KeyChain
import android.security.KeyChainException
import android.widget.Toast
import androidx.lifecycle.lifecycleScope
import androidx.activity.result.contract.ActivityResultContracts
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.mirror.AutoKeyChainIdentity
import java.security.KeyStoreException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal const val AUTO_IDENTITY_PREFS = "android_auto_identity"
internal const val AUTO_IDENTITY_ALIAS = "alias"

internal fun MainActivity.registerAutoIdentityInstaller() =
    registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        autoIdentityInstallResult(result.resultCode)
    }

private fun MainActivity.identityNotice(message: String) {
    KoveLog.add("android-auto", message)
    Toast.makeText(this, message, Toast.LENGTH_LONG).show()
}

internal fun MainActivity.installAutoIdentity() {
    try {
        autoIdentityInstaller.launch(KeyChain.createInstallIntent())
        KoveLog.add("android-auto", "instalar credencial: abierto el instalador de Android")
    } catch (error: ActivityNotFoundException) {
        identityNotice("No está disponible el instalador de credenciales de Android")
    } catch (error: SecurityException) {
        identityNotice("Android no permite abrir el instalador de credenciales")
    }
}

internal fun MainActivity.autoIdentityInstallResult(result: Int) {
    identityNotice(
        if (result == Activity.RESULT_OK) "Credencial instalada; selecciona la credencial para KoveNav"
        else "Instalación de credencial cancelada o no completada",
    )
}

internal fun MainActivity.selectAutoIdentity() {
    try {
        KeyChain.choosePrivateKeyAlias(this, { alias ->
            runOnUiThread {
                if (alias == null) {
                    identityNotice("Selección de credencial cancelada")
                } else {
                    lifecycleScope.launch {
                        try {
                            val saved = withContext(Dispatchers.IO) {
                                AutoKeyChainIdentity.validate(applicationContext, alias)
                                getSharedPreferences(AUTO_IDENTITY_PREFS, Context.MODE_PRIVATE)
                                    .edit().putString(AUTO_IDENTITY_ALIAS, alias).commit()
                            }
                            if (saved) identityNotice("Credencial seleccionada; enciende la opción Autónoma en Ajustes → Android Auto")
                            else identityNotice("No se pudo guardar la selección de credencial")
                        } catch (error: KeyChainException) {
                            identityNotice("Android no pudo acceder a la credencial seleccionada")
                        } catch (error: KeyStoreException) {
                            identityNotice("La credencial seleccionada no está disponible")
                        } catch (error: IllegalArgumentException) {
                            identityNotice("La credencial seleccionada no es válida")
                        } catch (error: SecurityException) {
                            identityNotice("Android denegó el acceso a la credencial seleccionada")
                        } catch (error: InterruptedException) {
                            identityNotice("Se interrumpió la selección de credencial")
                        }
                    }
                }
            }
        }, null, null, null, -1, null)
        KoveLog.add("android-auto", "seleccionar credencial: abierto el selector de Android")
    } catch (error: ActivityNotFoundException) {
        identityNotice("No está disponible el selector de credenciales de Android")
    } catch (error: SecurityException) {
        identityNotice("Android no permite abrir el selector de credenciales")
    }
}
