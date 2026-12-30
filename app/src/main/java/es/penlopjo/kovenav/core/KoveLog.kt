package es.penlopjo.kovenav.core

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.content.FileProvider
import es.penlopjo.kovenav.BuildConfig
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * Human readable log of the app, with three sinks so the rider can diagnose failures
 * in the field without a computer:
 *
 * 1. the phone UI (section 5, a 500 line ring buffer as a StateFlow);
 * 2. logcat, mirroring every line under the `KoveNav` tag;
 * 3. a rotating file in the app's own external folder,
 *    `Android/data/es.penlopjo.kovenav/files/logs/kovenav.log`, which can be
 *    shared from the UI (share/send by email, Telegram, etc.).
 *
 * File writes happen on a single background thread, so `add` never blocks the
 * BLE/TCP loops that call it.
 */
object KoveLog {

    /** logcat tag; `adb logcat -s KoveNav` shows the whole app log. */
    const val TAG = "KoveNav"

    private const val MAX_LINES = 500
    private const val MAX_FILE_BYTES = 2_000_000L
    private const val KEEP_SESSIONS = 12

    private val _lines = MutableStateFlow<List<String>>(emptyList())
    val lines: StateFlow<List<String>> = _lines

    private val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.ROOT)
    private val stampFmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT)
    private val fileFmt = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT)
    private val io = Executors.newSingleThreadExecutor { r ->
        Thread(r, "kove-log").apply { isDaemon = true }
    }
    /**
     * The main-thread post of the share actions. It is **nullable and guarded**: on a JVM
     * unit test there is no main looper, and `Handler(Looper.getMainLooper())` in a `val`
     * initializer kills the `KoveLog` object (the corridor tests run the same `add` path
     * the app runs, so the log must survive without a looper).
     */
    private val handler: Handler? = runCatching { Handler(Looper.getMainLooper()) }.getOrNull()
    private val writes = AtomicInteger(0)

    private var logDir: File? = null
    private var logFile: File? = null

    /**
     * Called once by the Application: enables the file sink, writes the session
     * header (device, app version) and prunes old sessions.
     */
    /** The app's external dir (the parent of `logs/`): the stores that live beside the log
     *  (routes, radars, the router's `brouter/`) resolve through it, so a door that needs a
     *  directory without a `Context` in hand does not invent a second one. */
    fun baseDir(): File? = logDir?.parentFile

    fun init(context: Context) {
        val app = context.applicationContext
        val dir = File(app.getExternalFilesDir(null), "logs")
        if (!dir.exists()) dir.mkdirs()
        logDir = dir
        logFile = File(dir, FILE_NAME)
        io.execute {
            append(header() + "\n" + stampFmt.format(Date()) + "  === inicio de sesión ===\n")
            prune(dir)
        }
        add("app", "registro en ${dir.absolutePath}/$FILE_NAME")
    }

    fun add(message: String) {
        val line = "${timeFmt.format(Date())}  $message"
        // A ring that keeps the NEWEST lines: `take(MAX_LINES)` on `it + line` keeps the first
        // 500 and drops everything after, so a long session leaves the last lines unread in the
        // phone UI and in the tests that read `dump()`.
        _lines.update { l ->
            val merged = l + line
            if (merged.size > MAX_LINES) merged.drop(merged.size - MAX_LINES) else merged
        }
        try {
            Log.d(TAG, line)
        } catch (_: Exception) {}
        val dir = logDir
        io.execute {
            if (dir == null) return@execute
            append("$line\n")
            if (writes.incrementAndGet() % 150 == 0) rotate(dir)
        }
    }

    /** Tagged log line: `add("nav", "route ok")` → `nav: route ok`. */
    fun add(tag: String, message: String) = add("$tag: $message")

    /** Clears the on-screen buffer; the file keeps the full history. */
    fun clear() {
        _lines.value = emptyList()
        add("app", "buffer de pantalla vaciado (el fichero conserva el histórico)")
    }

    /** All lines currently in memory, as text. */
    fun dump(): String = _lines.value.joinToString("\n")

    /**
     * Share the current session: writes a snapshot file and opens the system share
     * sheet, so the log can be sent from the phone alone (no PC, no cable).
     */
    fun share(context: Context) {
        val app = context.applicationContext
        io.execute {
            val dir = logDir
            if (dir == null) {
                handler?.post { add("app", "el registro no está inicializado") }
                return@execute
            }
            val snap = File(dir, "kovenav-share-${fileFmt.format(Date())}.log")
            val ok = try {
                snap.writeText(
                    buildString {
                        appendLine(header())
                        appendLine(stampFmt.format(Date()) + "  snapshot de ${_lines.value.size} líneas")
                        appendLine(_lines.value.joinToString("\n"))
                    },
                )
                true
            } catch (e: Exception) {
                handler?.post { add("app", "exportar log falló: ${e.message}") }
                false
            }
            if (!ok) return@execute
            val uri = try {
                FileProvider.getUriForFile(app, "${app.packageName}.fileprovider", snap)
            } catch (e: Exception) {
                handler?.post { add("app", "FileProvider rechazó el fichero: ${e.message}") }
                null
            } ?: return@execute
            handler?.post {
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    putExtra(Intent.EXTRA_SUBJECT, "KoveNav log")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                try {
                    app.startActivity(
                        Intent.createChooser(send, "Compartir registro KoveNav")
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                    add("app", "registro listo para compartir (${snap.name})")
                } catch (e: Exception) {
                    add("app", "no se pudo abrir el selector de compartir: ${e.message}")
                }
            }
        }
    }

    /** Shares a file the app wrote in its own external folder (log, GPX…). */
    fun shareFile(context: Context, file: File, mime: String, title: String) {
        val app = context.applicationContext
        val uri = try {
            FileProvider.getUriForFile(app, "${app.packageName}.fileprovider", file)
        } catch (e: Exception) {
            handler?.post { add("app", "FileProvider rechazó ${file.name}: ${e.message}") }
            null
        } ?: return
        handler?.post {
            val send = Intent(Intent.ACTION_SEND).apply {
                type = mime
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, title)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            try {
                app.startActivity(
                    Intent.createChooser(send, "Compartir $title")
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
                add("app", "${file.name} listo para compartir")
            } catch (e: Exception) {
                add("app", "no se pudo abrir el selector de compartir: ${e.message}")
            }
        }
    }

    /** Path of the log file, shown in the UI. */
    fun filePath(): String = logFile?.absolutePath ?: "sin inicializar"

    /**
     * Records an uncaught exception. The write is synchronous (the executor thread
     * dies with the process), so a crash is always present in the file the rider can
     * share from the phone.
     */
    fun logCrash(thread: Thread, t: Throwable) {
        val text = buildString {
            appendLine("${stampFmt.format(Date())}  CRASH en ${thread.name}")
            var cur: Throwable? = t
            var depth = 0
            while (cur != null && depth < 4) {
                appendLine("${cur.javaClass.name}: ${cur.message}")
                appendLine(cur.stackTrace.take(14).joinToString("\n"))
                cur = cur.cause
                depth++
            }
        }
        _lines.update { (it + "CRASH ${t.javaClass.simpleName}: ${t.message}").take(MAX_LINES) }
        try {
            Log.e(TAG, text)
        } catch (_: Exception) {}
        append(text)
    }

    // ---------------- internals ----------------

    private const val FILE_NAME = "kovenav.log"

    private fun header(): String =
        "KoveNav ${BuildConfig.VERSION_NAME} · Android ${Build.VERSION.RELEASE} · " +
            Build.MANUFACTURER + " " + Build.MODEL

    private fun append(text: String) {
        val f = logFile ?: return
        try {
            f.appendText(text)
        } catch (_: Exception) {}
    }

    /** Close the current log when it grows too big: it becomes a dated session file. */
    private fun rotate(dir: File) {
        val f = logFile ?: return
        if (f.length() < MAX_FILE_BYTES) return
        val archived = File(dir, "kovenav-${fileFmt.format(Date())}.log")
        try {
            if (f.renameTo(archived)) {
                logFile = File(dir, FILE_NAME)
                append(header() + "\n" + stampFmt.format(Date()) + "  === registro rotado ===\n")
            }
        } catch (_: Exception) {}
    }

    /** Keeps the last few session files so the folder never fills the storage. */
    private fun prune(dir: File) {
        val sessions = dir.listFiles { f -> f.name.startsWith("kovenav-") && f.name.endsWith(".log") }
            ?.sortedByDescending { it.lastModified() } ?: return
        sessions.drop(KEEP_SESSIONS).forEach { it.delete() }
    }
}
