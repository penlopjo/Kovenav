package es.penlopjo.kovenav.ride

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import java.util.Locale
import androidx.core.content.ContextCompat
import es.penlopjo.kovenav.MainActivity
import es.penlopjo.kovenav.core.FallDetector
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.RideAlerter
import es.penlopjo.kovenav.core.rideFix
import es.penlopjo.kovenav.nav.RideLocationSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlin.math.acos
import kotlin.math.sqrt

/**
 * Todo T2.2 · paso 2a: el **servicio en primer plano** de la detección de caída.
 *
 * Es un FGS `location` **propio**: parar el mirroring (`MirrorService`) no puede
 * apagar el SOS, así que vive en un servicio aparte con su tipo de primer plano
 * (`FOREGROUND_SERVICE_TYPE_LOCATION`) y su propio aviso en la cortina.
 *
 * Este paso 2a es el **esqueleto de detección**: registra el acelerómetro
 * (por debajo de 200 Hz —`SENSOR_DELAY_GAME`, ~50 Hz— para vigilar la batería),
 * lee la velocidad del GPS crudo ([rideFix], la fuente prevista para T2.2),
 * alimenta la máquina [FallDetector] y publica su estado en [sosState].
 *
 * Sobre ese esqueleto (paso 2b) vive la **cuenta atrás de 30 s**: al confirmar
 * la caída suena y vibra un aviso de alta prioridad con un botón **Cancelar**, y
 * si llega a cero engancha el envío del SOS ([triggerSos]; el SMS concreto llega
 * en el paso 2c). La notificación a pantalla completa y el selector de contactos
 * quedan para los pasos siguientes.
 *
 * **Apagado por defecto** (Todo T2.2): nada de esto arranca solo; lo enciende el
 * rider desde Ajustes (paso 2d). **No es un dispositivo certificado**: la
 * pantalla de ajustes tiene que decirlo.
 *
 * **Sin fix de velocidad no se abre la ventana**: sin velocidad no se puede
 * confirmar que la bici está parada (< 5 km/h), así que [UNKNOWN_SPEED_KMH] hace
 * que la máquina se quede en IDLE (conservador: preferido a una falsa alarma que
 * envíe un SMS). El campo decidirá si la velocidad por BLE compensa la ausencia de GPS.
 */
class SosService : Service() {

    /** La máquina de estados pura ([FallDetector]); una instancia por servicio. */
    private val detector = FallDetector()

    /** El estado de la vigilancia, para que la UI (paso 2d) lo observe. */
    private val _sosState = MutableStateFlow(FallDetector.State.IDLE)
    val sosState: StateFlow<FallDetector.State> = _sosState

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val handler = Handler(Looper.getMainLooper())

    private var sensorManager: SensorManager? = null
    private var accelerometer: Sensor? = null

    /** Vector de gravedad de referencia (la orientación del móvil al arrancar). El
     *  cambio de orientación se mide como el ángulo entre este vector y el actual.
     *  `null` = sin capturar (se captura en la primera muestra). Se reinicia al
     *  arrancar la vigilancia y al cancelar. */
    private var baselineGravity: FloatArray? = null

    /** Evita un doble arranque (un `startForegroundService` repetido no reinicia
     *  la baseline ni re-registra el sensor). */
    private var sensing = false

    /** La coroutine de la cuenta atrás de 30 s (`null` = sin cuenta atrás viva). */
    private var countdownJob: Job? = null

    /** Segundos que quedan de cuenta atrás; lo pinta el aviso de alerta. */
    private var countdownRemaining = COUNTDOWN_SECONDS

    override fun onCreate() {
        super.onCreate()
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopSensing()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_CANCEL -> {
                // El rider canceló el SOS (falsa alarma): para la cuenta atrás pero
                // sigue vigilando (aún va en la bici).
                cancelCountdown()
            }
            // Sin acción (arranque pegajoso tras un kill) o acción de arranque: vigilar.
            else -> startSensing()
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        stopSensing()
        scope.cancel()
        super.onDestroy()
    }

    // ---------------- Ciclo de vida de la vigilancia ----------------

    /** Entra en primer plano (tipo `location`), pide el GPS y registra el acelerómetro. */
    private fun startSensing() {
        if (sensing) return
        sensing = true
        val type = ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
        val started = runCatching { startForeground(NOTIFICATION_ID, buildNotification(), type) }
        if (started.isFailure) {
            val e = started.exceptionOrNull()
            KoveLog.add(
                "sos",
                "el servicio no pudo entrar en primer plano: ${e?.javaClass?.simpleName} · ${e?.message}",
            )
            sensing = false
            stopSelf()
            return
        }
        // El GPS da la velocidad (el acelerómetro, el impacto y la orientación).
        RideLocationSource.acquire(this, OWNER)
        val sm = ContextCompat.getSystemService(this, SensorManager::class.java)
        sensorManager = sm
        accelerometer = sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        baselineGravity = null // la orientación de referencia se captura en la primera muestra
        accelerometer?.let {
            sm?.registerListener(sensorListener, it, SensorManager.SENSOR_DELAY_GAME)
        }
        KoveLog.add("sos", "vigilancia de caída encendida (acelerómetro ~50 Hz)")
    }

    /** Deja de registrar, suelta el GPS y cancela cualquier sospecha/alarma. */
    private fun stopSensing() {
        if (!sensing) return
        sensing = false
        countdownJob?.cancel()
        countdownJob = null
        dismissAlert()
        sensorManager?.unregisterListener(sensorListener)
        accelerometer = null
        baselineGravity = null
        RideLocationSource.release(this, OWNER)
        detector.cancel()
        _sosState.value = FallDetector.State.IDLE
        KoveLog.add("sos", "vigilancia de caída apagada")
    }

    // ---------------- El oído de la caída ----------------

    /**
     * Una muestra del acelerómetro (~50 Hz): calcula la aceleración en *g*, el
     * cambio de orientación respecto a la baseline y lee la velocidad del GPS, y
     * alimenta [detector]. Sólo registra en el log los cambios que importan
     * (entrada en sospecha y alarma); el cancelo por movimiento es un falso
     * positivo rutinario y no ensucia el log de campo.
     */
    /** Número para las líneas de log, con el locale del dispositivo (la coma del log en
     *  español no es un punto; el lint pide el locale explícito). */
    private fun num(value: Double, decimals: Int): String =
        String.format(Locale.getDefault(), "%.$decimals" + "f", value)

    private val sensorListener = object : SensorEventListener {
        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
            // La precisión del acelerómetro no importa para la detección.
        }

        override fun onSensorChanged(event: SensorEvent) {
            if (event.sensor.type != Sensor.TYPE_ACCELEROMETER) return
            val x = event.values[0]
            val y = event.values[1]
            val z = event.values[2]
            val magG = sqrt((x * x + y * y + z * z).toDouble()) / GRAVITY_MS2
            val raw = floatArrayOf(x, y, z)
            val base = baselineGravity
            val tiltDeg = if (base == null) {
                baselineGravity = raw
                0.0
            } else {
                angleBetween(base, raw)
            }
            val fix = rideFix.value
            val speedKmh = if (fix != null && fix.speedMps >= 0f) fix.speedMps * 3.6 else UNKNOWN_SPEED_KMH
            val sample = FallDetector.Sample(SystemClock.elapsedRealtime(), magG, speedKmh, tiltDeg)
            val newState = detector.update(sample)
            if (newState != _sosState.value) {
                _sosState.value = newState
                when (newState) {
                    FallDetector.State.SUSPECT ->
                        KoveLog.add(
                            "sos",
                            "impacto con la bici parada: 30 s para cancelar " +
                                "(acel ${num(sample.accelG, 1)} g, " +
                                "${num(sample.speedKmh, 0)} km/h, " +
                                "inclinado ${num(sample.tiltDeg, 0)}°)",
                        )
                    FallDetector.State.ALARM -> {
                        KoveLog.add(
                            "sos",
                            "caída confirmada: cuenta atrás de 30 s " +
                                "(acel ${num(sample.accelG, 1)} g, " +
                                "${num(sample.speedKmh, 0)} km/h, " +
                                "inclinado ${num(sample.tiltDeg, 0)}°)",
                        )
                        startCountdown()
                    }
                    FallDetector.State.IDLE -> Unit // el cancelo por movimiento no se registra
                }
            }
        }
    }

    // ---------------- La cuenta atrás de 30 s ----------------

    /**
     * Arranca la cuenta atrás de 30 s: un aviso de alerta con **Cancelar**, anuncio
     * por voz y vibración. Si llega a cero engancha [triggerSos]; si el rider pulsa
     * **Cancelar**, [cancelCountdown] la para y la vigilancia continúa.
     */
    private fun startCountdown() {
        if (countdownJob?.isActive == true) return // ya hay una cuenta atrás corriendo
        countdownRemaining = COUNTDOWN_SECONDS
        updateAlertNotification(countdownRemaining)
        RideAlerter.speak(
            "Posible caída. Cuenta atrás de 30 segundos para enviar un SOS",
            "sos:countdown:${SystemClock.elapsedRealtime()}",
        )
        countdownJob = scope.launch {
            for (s in COUNTDOWN_SECONDS downTo 1) {
                countdownRemaining = s
                updateAlertNotification(s)
                RideAlerter.buzz()
                delay(1000)
            }
            triggerSos()
        }
    }

    /** Para la cuenta atrás (el rider canceló): quita el aviso, devuelve la máquina
     *  a IDLE y la vigilancia continúa. */
    private fun cancelCountdown() {
        countdownJob?.cancel()
        countdownJob = null
        dismissAlert()
        detector.cancel()
        _sosState.value = FallDetector.State.IDLE
        KoveLog.add("sos", "cuenta atrás cancelada por el rider: falsa alarma")
    }

    /** La cuenta atrás llegó a cero: envía el SMS de SOS a los contactos guardados
     *  ([SosSender]). Sin fix de GPS se registra y **no** se envía: un SOS sin
     *  ubicación es casi inútil, y como llegamos aquí por SUSPECT había velocidad,
     *  así que hubo fix. */
    private fun triggerSos() {
        dismissAlert()
        val fix = rideFix.value
        if (fix == null) {
            KoveLog.add("sos", "cuenta atrás terminada: SOS sin ubicación (no hay fix GPS)")
            return
        }
        SosSender.sendSms(this, fix.lat, fix.lng, test = false)
    }

    private fun dismissAlert() {
        getSystemService(NotificationManager::class.java).cancel(ALERT_NOTIFICATION_ID)
    }

    private fun updateAlertNotification(seconds: Int) {
        getSystemService(NotificationManager::class.java)
            .notify(ALERT_NOTIFICATION_ID, buildAlertNotification(seconds))
    }

    private fun buildAlertNotification(seconds: Int): Notification {
        val cancel = PendingIntent.getService(
            this, 2, Intent(this, SosService::class.java).apply { action = ACTION_CANCEL },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(this, CHANNEL_SOS_ALERT)
            .setContentTitle("⚠ Posible caída")
            .setContentText("SOS en $seconds s · pulsa para cancelar")
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setContentIntent(cancel)
            // A pantalla completa (spec de Todo T2.2): al encender la pantalla, tocar la
            // notificación cancela la cuenta atrás. En Android 14+ el sistema sólo concede
            // USE_FULL_SCREEN_INTENT a apps de llamada/alarma; si no llega, la alerta queda
            // como heads-up del canal IMPORTANCE_HIGH, que también interrumpe.
            .setFullScreenIntent(cancel, true)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Cancelar", cancel)
            .setCategory(Notification.CATEGORY_ALARM)
            .setOngoing(true)
            .build()
    }

    // ---------------- Notificación del primer plano ----------------

    private fun createChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "KoveNav · vigilancia de caída",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Detección de caída y SOS (no es un dispositivo certificado)"
            setShowBadge(false)
        }
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)

        // La alerta de caída: prioridad alta (heads-up + sonido) y vibración. Es un
        // canal aparte porque el de primer plano es LOW (sólo se ve en la cortina).
        val alertChannel = NotificationChannel(
            CHANNEL_SOS_ALERT,
            "KoveNav · alerta de caída",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "Cuenta atrás de SOS tras una posible caída"
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 600, 400)
        }
        getSystemService(NotificationManager::class.java).createNotificationChannel(alertChannel)
    }

    private fun buildNotification(): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, SosService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(this, CHANNEL_ID)
            .setContentTitle("KoveNav")
            .setContentText("Vigilancia de caída activa")
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setContentIntent(open)
            .addAction(android.R.drawable.ic_media_pause, "Apagar vigilancia", stop)
            .setOngoing(true)
            .build()
    }

    companion object {
        const val ACTION_START = "es.penlopjo.kovenav.action.START_SOS"
        const val ACTION_STOP = "es.penlopjo.kovenav.action.STOP_SOS"
        const val ACTION_CANCEL = "es.penlopjo.kovenav.action.CANCEL_SOS"

        /** El dueño del GPS de la vigilancia (un consumidor más de [RideLocationSource]). */
        const val OWNER = "sos"

        /** Arranca la vigilancia de caída (servicio en primer plano `location`). Lo llaman el
         *  interruptor de Ajustes y el arranque automático al iniciar; llamarlo dos veces es
         *  seguro (el servicio evita el doble arranque con `sensing`). */
        fun start(context: Context) {
            ContextCompat.startForegroundService(
                context,
                Intent(context, SosService::class.java).apply { action = ACTION_START },
            )
        }

        /** Para la vigilancia y quita la notificación. Lo llaman el botón «Apagar vigilancia»
         *  y el interruptor de Ajustes (ACTION_STOP → `stopSelf`). */
        fun stop(context: Context) {
            context.startService(
                Intent(context, SosService::class.java).apply { action = ACTION_STOP },
            )
        }

        internal const val CHANNEL_ID = "kovenav_sos"
        internal const val NOTIFICATION_ID = 1002

        /** El canal de la alerta de caída (prioridad alta) y su notificación. */
        internal const val CHANNEL_SOS_ALERT = "kovenav_sos_alert"
        internal const val ALERT_NOTIFICATION_ID = 1003

        /** Duración de la cuenta atrás del SOS, en segundos. */
        internal const val COUNTDOWN_SECONDS = 30

        /** Gravedad estándar en m/s², para pasar el acelerómetro a *g*. */
        private const val GRAVITY_MS2 = 9.80665

        /** Velocidad de reserva cuando el GPS no tiene fix: por encima del umbral de
         *  parada, así la máquina no abre la ventana sin poder confirmar que la bici
         *  está parada (conservador: nada de falsas alarmas con SMS). */
        private const val UNKNOWN_SPEED_KMH = 99.0
    }
}

/** Ángulo (grados) entre dos vectores; 0 si alguno tiene módulo nulo. */
private fun angleBetween(a: FloatArray, b: FloatArray): Double {
    val dot = a[0] * b[0] + a[1] * b[1] + a[2] * b[2]
    val na = sqrt((a[0] * a[0] + a[1] * a[1] + a[2] * a[2]).toDouble())
    val nb = sqrt((b[0] * b[0] + b[1] * b[1] + b[2] * b[2]).toDouble())
    if (na == 0.0 || nb == 0.0) return 0.0
    val cos = (dot / (na * nb)).coerceIn(-1.0, 1.0)
    return Math.toDegrees(acos(cos))
}