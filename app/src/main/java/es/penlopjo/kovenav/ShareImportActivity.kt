package es.penlopjo.kovenav

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.IntentCompat
import androidx.lifecycle.lifecycleScope
import com.google.android.gms.maps.model.LatLng
import es.penlopjo.kovenav.core.GpxKml
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.RouteOps
import es.penlopjo.kovenav.core.SharedLink
import es.penlopjo.kovenav.core.rideFix
import es.penlopjo.kovenav.ui.PlacesSearch
import es.penlopjo.kovenav.ui.Prediction
import es.penlopjo.kovenav.ui.kovePalNow
import es.penlopjo.kovenav.ui.koveCard
import es.penlopjo.kovenav.ui.koveSurface
import es.penlopjo.kovenav.ui.theme.KoveNavTheme
import es.penlopjo.kovenav.ui.theme.KovePal
import es.penlopjo.kovenav.ui.theme.KoveSpace
import es.penlopjo.kovenav.ui.theme.KoveSp
import es.penlopjo.kovenav.ui.theme.KoveType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/**
 * Todo T1.1: **abrir y compartir desde otras apps** — un GPX/KML/GeoJSON desde WhatsApp, Drive
 * o el gestor de ficheros; un sitio compartido desde Google Maps (`geo:`, URLs de Maps, enlaces
 * cortos); un texto sin coordenadas (se busca con Places y el rider elige).
 *
 * La actividad **confirma antes de escribir**: `Añadir` suma las paradas a la carta
 * ([RouteOps.appendStops]), `Sustituir` la cambia ([RouteOps.replaceRoute]), `Cancelar` vuelve.
 * Nada se aplica hasta que el rider pulsa un botón, así que una rotación o un proceso muerto
 * nunca importan dos veces — la confirmación vuelve a salir. La actividad va en vertical y no
 * entra en recientes: es una puerta de paso, no una pantalla.
 *
 * La regla de lo que resuelve un enlace es **pura** ([SharedLink], caminata por
 * [SharedLinkTest]); el fichero se lee **fuera del hilo principal** con tope de tamaño
 * ([MAX_BYTES]) y **una URL nunca pasa a [GpxKml.parse]** (la URL no es el fichero). Los
 * controles de esta pantalla **no registran clave de anilla** (norma dura 2): es una puerta de
 * paso del teléfono, como los menús `ui/PhoneUi*.kt`, y el panel nunca la pinta.
 */
class ShareImportActivity : ComponentActivity() {

    /** Lo que el intento recibido resolvió. */
    private sealed interface Pending {
        data class Loading(val what: String) : Pending

        /** Fichero leído: sus paradas esperan la puerta del rider. */
        data class Stops(val name: String, val stops: List<Prediction>) : Pending

        /** Un sitio compartido (Maps/geo/enlace corto): una parada espera la puerta. */
        data class Coord(val lat: Double, val lng: Double, val label: String?) : Pending

        /** Texto sin coordenadas: resultados de Places, el rider elige uno. */
        data class Search(val query: String, val results: List<Prediction>, val chosen: Prediction?, val loaded: Boolean = false) : Pending

        data class Failed(val reason: String) : Pending
    }

    private var pending by mutableStateOf<Pending?>(null)
    private val search by lazy { PlacesSearch(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (pending == null) {
            // La puerta es audible (norma dura 5): lo que se comparte se nombra en la lengua del
            // rider, y en campo se ve si un WhatsApp/Drive/Maps dejó de llegar.
            KoveLog.add("share", "compartido: ${describeIntent()}")
            pending = Pending.Loading("recibiendo…")
            processIntent()
        }
        setContent {
            KoveNavTheme {
                ShareImportContent(
                    pending = pending,
                    onAdd = { stops ->
                        RouteOps.appendStops(this, stops, "lo compartido")
                        openMain()
                    },
                    onReplace = { stops ->
                        RouteOps.replaceRoute(this, stops, "lo compartido")
                        openMain()
                    },
                    onCancel = { finish() },
                    onPick = { p -> (pending as? Pending.Search)?.let { pending = it.copy(chosen = p) } },
                )
            }
        }
    }

    /** Lo compartido y hacia dónde va la carta: la puerta de siempre (la app), sin instancia
     *  nueva de esta actividad detrás (norma dura 5: el log nombra la superficie). */
    private fun openMain() {
        startActivity(Intent(this, MainActivity::class.java))
        finish()
    }

    /** Lo que se comparte y hacia dónde: la acción y el tipo, con lo que traiga (el host del
     *  enlace, «fichero» o «texto»). El paquete del emisor no viaja en el intento (Android no
     *  lo expone por privacidad), así que la línea nombra lo compartido, no quién lo mandó. */
    private fun describeIntent(): String {
        val what = when {
            intent.data != null -> intent.data?.host ?: "enlace"
            intent.hasExtra(Intent.EXTRA_STREAM) -> "fichero"
            intent.getStringExtra(Intent.EXTRA_TEXT) != null -> "texto"
            else -> "nada"
        }
        return "${intent.action ?: "sin acción"} $what (${intent.type ?: "sin tipo"})"
    }

    private fun processIntent() {
        when {
            intent.action == Intent.ACTION_SEND && intent.type == "text/plain" ->
                handleText(intent.getStringExtra(Intent.EXTRA_TEXT))

            intent.action == Intent.ACTION_SEND && intent.hasExtra(Intent.EXTRA_STREAM) ->
                handleFile(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))

            intent.action == Intent.ACTION_VIEW -> {
                val uri = intent.data
                when {
                    uri == null -> fail("el intento no traía nada que abrir")
                    uri.scheme == "content" || uri.scheme == "file" -> handleFile(uri)
                    else -> handleLink(uri.toString())
                }
            }

            else -> fail("no reconocí lo compartido")
        }
    }

    private fun fail(reason: String) {
        KoveLog.add("share", reason)
        pending = Pending.Failed(reason)
    }

    // ------------------------------------------------------------------ ficheros

    private sealed interface FileRead {
        data class Ok(val name: String, val text: String) : FileRead
        data class TooBig(val mb: Int) : FileRead
        object Unreadable : FileRead
    }

    /** El fichero **fuera del hilo principal** (Todo T1.1): nombre con
     *  `OpenableColumns.DISPLAY_NAME`, tope de tamaño [MAX_BYTES] — ni una URL pasa a
     *  [GpxKml.parse] (aquí solo entra texto), ni un fichero de 500 MB entra en el teléfono. */
    private fun readFile(uri: Uri): FileRead {
        var name: String? = null
        var size = -1L
        runCatching {
            contentResolver.query(uri, null, null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val iName = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val iSize = c.getColumnIndex(OpenableColumns.SIZE)
                    if (iName >= 0 && !c.isNull(iName)) name = c.getString(iName)
                    if (iSize >= 0 && !c.isNull(iSize)) size = c.getLong(iSize)
                }
            }
        }
        if (size > MAX_BYTES) return FileRead.TooBig((size / 1_000_000).toInt())
        val stream = runCatching { contentResolver.openInputStream(uri) }.getOrNull()
            ?: return FileRead.Unreadable
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(8192)
        stream.use { input ->
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                if (out.size() + n > MAX_BYTES) return FileRead.TooBig(MAX_BYTES / 1_000_000)
                out.write(buf, 0, n)
            }
        }
        return FileRead.Ok(name ?: uri.lastPathSegment ?: "ruta", out.toByteArray().toString(Charsets.UTF_8))
    }

    private fun handleFile(uri: Uri?) {
        if (uri == null) {
            fail("el fichero no venía en el intento")
            return
        }
        pending = Pending.Loading("leyendo el fichero…")
        lifecycleScope.launch {
            val read = withContext(Dispatchers.IO) { readFile(uri) }
            pending = when (read) {
                is FileRead.Unreadable -> Pending.Failed("no se pudo leer el fichero")
                is FileRead.TooBig -> Pending.Failed("el fichero pesa más de ${read.mb} MB: KoveNav no lo abre")
                is FileRead.Ok -> {
                    val stops = withContext(Dispatchers.Default) { GpxKml.stopsOfText(read.text, read.name) }
                    if (stops.isEmpty()) {
                        Pending.Failed("${read.name} no tenía puntos (GPX, KML o GeoJSON)")
                    } else {
                        Pending.Stops(read.name, stops)
                    }
                }
            }
        }
    }

    // ------------------------------------------------------------------ enlaces y texto

    private fun handleLink(url: String) {
        pending = Pending.Loading("reconociendo el enlace…")
        when (val target = SharedLink.parse(url)) {
            is SharedLink.Target.Coord -> pending = Pending.Coord(target.lat, target.lng, target.label)
            is SharedLink.Target.Short -> followShort(target.url)
            is SharedLink.Target.Text -> startSearch(target.query)
            null -> fail("no reconocí el enlace: $url")
        }
    }

    private fun handleText(text: String?) {
        val t = text.orEmpty().trim()
        if (t.isEmpty()) {
            fail("el texto compartido venía vacío")
            return
        }
        pending = Pending.Loading("reconociendo el texto…")
        when (val target = SharedLink.fromText(t)) {
            is SharedLink.Target.Coord -> pending = Pending.Coord(target.lat, target.lng, target.label)
            is SharedLink.Target.Short -> followShort(target.url)
            is SharedLink.Target.Text -> startSearch(t)
        }
    }

    private fun startSearch(query: String) {
        pending = Pending.Search(query, emptyList(), null)
        val around = rideFix.value?.let { LatLng(it.lat, it.lng) }
        // `callback` va como argumento, **no** como lambda final: el último parámetro de
        // `predictions` es `establishmentsOnly`, y la lambda final se ligaría a él.
        search.predictions(query, around, callback = { results ->
            (pending as? Pending.Search)?.let { pending = it.copy(results = results, loaded = true) }
        })
    }

    /** Enlace corto: seguir las redirecciones **fuera del hilo principal**, solo `https`, solo
     *  hosts de Google y [MAX_HOPS] saltos como máximo (Todo T1.1). El URL final vuelve por
     *  [SharedLink.parse]; si no es de Google o no acaba, la actividad lo dice y nada más. */
    private fun followShort(url: String) {
        lifecycleScope.launch {
            val final = withContext(Dispatchers.IO) { resolveRedirects(url) }
            if (final == null) {
                fail("el enlace corto no se pudo abrir (solo https de Google, $MAX_HOPS saltos como máximo)")
            } else {
                handleLink(final)
            }
        }
    }

    private fun resolveRedirects(start: String): String? {
        var current = start
        repeat(MAX_HOPS) {
            val conn = runCatching { URL(current).openConnection() as HttpURLConnection }.getOrNull() ?: return null
            // La redirección se sigue a mano: cada salto se comprueba (https y host de Google)
            // antes de tocar el siguiente.
            conn.instanceFollowRedirects = false
            conn.connectTimeout = 8000
            conn.readTimeout = 8000
            conn.setRequestProperty("User-Agent", "KoveNav")
            val code = runCatching { conn.responseCode }.getOrNull() ?: return null
            if (code !in 300..399) return current // el URL final (200, o un error: se intenta)
            val loc = conn.getHeaderField("Location") ?: return null
            current = runCatching { URL(URL(current), loc).toString() }.getOrNull() ?: return null
            val u = URL(current)
            if (u.protocol != "https" || !isGoogleHost(u.host)) return null
        }
        return null // demasiados saltos
    }

    private fun isGoogleHost(host: String): Boolean {
        val h = host.lowercase()
        return h == "goo.gl" || h == "maps.app.goo.gl" || h == "g.co" ||
            h == "google.com" || h.endsWith(".google.com")
    }

    // ------------------------------------------------------------------ la carta de confirmación

    @Composable
    private fun ShareImportContent(
        pending: Pending?,
        onAdd: (List<Prediction>) -> Unit,
        onReplace: (List<Prediction>) -> Unit,
        onCancel: () -> Unit,
        onPick: (Prediction) -> Unit,
    ) {
        val pal = kovePalNow()
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(pal.screen)
                // La carta nace en el área segura: el notch y las barras del teléfono no se comen
                // el título ni los botones (el fallo del campo 2026-12-28: «No se pudo abrir» bajo el recorte).
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(KoveSpace.PAD.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(KoveSpace.XS.dp),
        ) {
            when (val p = pending) {
                null -> Unit
                is Pending.Loading -> Card { Text(p.what, color = pal.soft, fontSize = KoveSp.BODY.sp) }
                is Pending.Failed -> Card {
                    Text(KoveType.head("No se pudo abrir"), style = KoveType.cardTitle, color = pal.ink)
                    Text(p.reason, color = pal.soft, fontSize = KoveSp.BODY.sp)
                    DoorRow(onCancel = onCancel, cancelLabel = "Volver")
                }
                is Pending.Coord -> {
                    val label = p.label ?: "%.5f, %.5f".format(p.lat, p.lng)
                    Card {
                        Text(KoveType.head("Sitio compartido"), style = KoveType.cardTitle, color = pal.ink)
                        Text(label, color = pal.soft, fontSize = KoveSp.BODY.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text("%.5f, %.5f".format(p.lat, p.lng), color = pal.soft, fontSize = KoveSp.META.sp)
                        DoorRow(
                            onAdd = { onAdd(listOf(coordStop(p.lat, p.lng, p.label))) },
                            onReplace = { onReplace(listOf(coordStop(p.lat, p.lng, p.label))) },
                            onCancel = onCancel,
                        )
                    }
                }
                is Pending.Stops -> Card {
                    Text(KoveType.head("Ruta compartida"), style = KoveType.cardTitle, color = pal.ink)
                    Text(p.name, color = pal.soft, fontSize = KoveSp.BODY.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${p.stops.size} parada(s)", color = pal.soft, fontSize = KoveSp.META.sp)
                    DoorRow(onAdd = { onAdd(p.stops) }, onReplace = { onReplace(p.stops) }, onCancel = onCancel)
                }
                is Pending.Search -> {
                    Card {
                        Text(KoveType.head("Buscar") + " «${p.query}»", style = KoveType.cardTitle, color = pal.ink)
                        when {
                            !p.loaded -> Text("Buscando…", color = pal.soft, fontSize = KoveSp.BODY.sp)
                            p.results.isEmpty() -> Text("Sin resultados para «${p.query}»", color = pal.soft, fontSize = KoveSp.BODY.sp)
                            p.chosen != null -> Text("Elegido: ${p.chosen.primary}", color = pal.soft, fontSize = KoveSp.BODY.sp)
                        }
                    }
                    p.results.forEach { r ->
                        ResultRow(r, selected = p.chosen?.placeId == r.placeId, pal = pal, onPick = onPick)
                    }
                    if (p.chosen != null) {
                        Card {
                            DoorRow(
                                onAdd = { onAdd(listOf(p.chosen)) },
                                onReplace = { onReplace(listOf(p.chosen)) },
                                onCancel = onCancel,
                            )
                        }
                    }
                }
            }
        }
    }

    /** La parada de un punto compartido: la misma clave `coord:` que usan las importaciones,
     *  así la guía del SDK la recibe como coordenada (Todo T0.2) y las paradas se deduplican. */
    private fun coordStop(lat: Double, lng: Double, label: String?): Prediction = Prediction(
        placeId = GpxKml.coordId(lat, lng),
        primary = label?.ifEmpty { null } ?: "parada",
        secondary = "%.5f, %.5f".format(lat, lng),
    )

    /** La carta de la confirmación: la misma forma que toda carta de la app (`koveCard`). */
    @Composable
    private fun Card(content: @Composable ColumnScope.() -> Unit) {
        Column(
            modifier = Modifier.fillMaxWidth().koveCard().padding(KoveSpace.PAD.dp),
            verticalArrangement = Arrangement.spacedBy(KoveSpace.XS.dp),
            content = content,
        )
    }

    @Composable
    private fun ResultRow(p: Prediction, selected: Boolean, pal: KovePal, onPick: (Prediction) -> Unit) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .koveSurface(accent = if (selected) pal.accent else pal.outline)
                .clickable { onPick(p) }
                .padding(KoveSpace.XS.dp),
        ) {
            Text(p.primary, color = pal.ink, fontSize = KoveSp.BODY.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (p.secondary.isNotEmpty()) {
                Text(p.secondary, color = pal.soft, fontSize = KoveSp.META.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }

    /** `Añadir / Sustituir / Cancelar`: las tres puertas de esta actividad. `Cancelar` vuelve a
     *  la app de la que vino; `Añadir` y `Sustituir` pasan por [RouteOps] y abren la carta. */
    @Composable
    private fun DoorRow(
        onAdd: (() -> Unit)? = null,
        onReplace: (() -> Unit)? = null,
        onCancel: () -> Unit,
        cancelLabel: String = "Cancelar",
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(KoveSpace.XS.dp)) {
            if (onAdd != null) {
                Button(onClick = onAdd, modifier = Modifier.weight(1f)) { Text("Añadir") }
            }
            if (onReplace != null) {
                Button(onClick = onReplace, modifier = Modifier.weight(1f)) { Text("Sustituir") }
            }
            OutlinedButton(onClick = onCancel, modifier = Modifier.weight(1f)) { Text(cancelLabel) }
        }
    }

    private companion object {
        /** El tope de tamaño de un fichero compartido (Todo T1.1): 5 MB. Un GPX de un viaje
         *  entero pesa décimas de MB; algo de 5 MB ya no es una ruta. */
        const val MAX_BYTES = 5_000_000

        /** Saltos de redirección como máximo al seguir un enlace corto (Todo T1.1). */
        const val MAX_HOPS = 5
    }
}