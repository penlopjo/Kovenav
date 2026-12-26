package es.penlopjo.kovenav.ui

import android.annotation.SuppressLint
import android.content.Intent
import android.webkit.CookieManager
import android.webkit.WebView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import es.penlopjo.kovenav.ShareImportActivity
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.RemoteUiKeys
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** La home de Wikiloc: la webview abre aquí; el rider busca y descarga como en el navegador. */
private const val WIKILO_HOME = "https://es.wikiloc.com/"

/**
 * **Buscar en Wikiloc** (T4.3, vía B): la webview donde el rider busca y descarga rutas como en un
 * navegador — el navegador pasa el desafío de Cloudflare del sitio y un cliente programático no
 * (spike 2026-12-26, `tmp/wikiloc/2026-12-26-spike/notes.txt`).
 *
 * El login pasa por aquí: si la cuenta del rider es «login con Google», Google puede rechazar el
 * sign-in embebido en una webview; entonces quedan las rutas públicas o la puerta de compartir del
 * navegador (la que ya existía).
 *
 * El GPX que baja no inventa puerta: se escribe en la caché de la app y entra por
 * [ShareImportActivity] — la confirmación Añadir/Sustituir/Cancelar que ya existe y la única que
 * escribe en `RouteOps`. Regla dura 5: las puertas de esta pantalla escriben su línea en el log
 * («wikiloc: …»). La webview se opera a mano (el sitio es táctil); el anillo sólo tiene la puerta
 * [RemoteUiKeys.WIK_OPEN] que abre esta pantalla.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun PhoneUiWikilocScreen(form: PhoneUiForm) {
    val context = LocalContext.current
    var screen by form.screen
    LaunchedEffect(Unit) { KoveLog.add("wikiloc", "se abre la búsqueda de Wikiloc") }
    TopBar("Wikiloc", { screen = PhoneUiScreen.Main })
    AndroidView(
        modifier = Modifier,
        factory = { ctx ->
            WebView(ctx).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                // La sesión de Wikiloc vive en estos dos almacenes (cookies + localStorage) y
                // sobreviven a los reinicios de la app: el rider entra una vez y las siguientes
                // veces ya está logueado. Ojo: si el sitio sólo ofrece «login con Google», Google
                // puede rechazar el sign-in embebido en una webview no verificada (docs/wikiloc.md).
                settings.databaseEnabled = true
                CookieManager.getInstance().setAcceptCookie(true)
                setDownloadListener { url: String, _: String?, _: String?, _: String?, _: Long ->
                    importGpx(ctx, url)
                }
                loadUrl(WIKILO_HOME)
            }
        },
    )
}

/**
 * Baja el [url] con las cookies de la sesión de la webview (para que las rutas que exigen login
 * bajen también), lo guarda en la caché `wikiloc/` y lo entrega a [ShareImportActivity]. Una línea
 * de log por puerta (regla dura 5); si la descarga falla, el log lo dice con palabras y la pantalla
 * queda como estaba.
 */
private fun importGpx(context: android.content.Context, url: String) {
    val name = url.substringAfterLast('/').substringBefore('?').ifBlank { "ruta" }
        .let { if (Regex("""\.(gpx|kml|kmz)$""", RegexOption.IGNORE_CASE).matches(it)) it else "$it.gpx" }
    runCatching {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            CookieManager.getInstance().getCookie(url)?.let { setRequestProperty("Cookie", it) }
            connectTimeout = 15000
            readTimeout = 30000
        }
        val bytes = conn.inputStream.use { it.readBytes() }
        val dir = File(context.cacheDir, "wikiloc").apply { mkdirs() }
        val file = File(dir, name).apply { writeBytes(bytes) }
        KoveLog.add("wikiloc", "GPX descargado: $name (${bytes.size} bytes)")
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        context.startActivity(Intent(Intent.ACTION_VIEW, uri).setClass(context, ShareImportActivity::class.java))
    }.onFailure {
        KoveLog.add("wikiloc", "la descarga no pudo hacerse: ${it.javaClass.simpleName}")
    }
}