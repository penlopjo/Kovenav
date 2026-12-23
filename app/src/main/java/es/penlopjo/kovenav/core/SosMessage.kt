package es.penlopjo.kovenav.core

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Todo T2.2: el **mensaje** del SMS de SOS, puro (se testea en JVM). Lo construye
 * [ride/SosSender] cuando la cuenta atrás del SOS llega a cero (o el rider pulsa
 * «Probar»), y aquí sólo se decide el texto: la hora y el enlace de Maps.
 *
 * El enlace es `https://maps.google.com/?q=lat,lng` (la forma que pide la spec de
 * Todo T2.2), con **separador decimal de punto** ([Locale.US]): una URL exige
 * puntos, no comas, o Google Maps no la interpreta.
 *
 * El modo **prueba** antepone `PRUEBA · ` al texto: el botón «Probar» de Ajustes
 * (paso 2d) manda un SMS real con esa marca para que el rider vea cómo llega, sin
 * poder confundirlo con una caída de verdad. **Nunca** se envía nada en modo
 * simulación silenciosa: o es el texto normal, o lleva la marca `PRUEBA`.
 */
object SosMessage {

    /** El enlace de Maps con las coordenadas: `https://maps.google.com/?q=lat,lng`.
     *  Seis decimales (~0,1 m de precisión) y punto decimal ([Locale.US]). */
    fun mapsLink(lat: Double, lng: Double): String =
        "https://maps.google.com/?q=%.6f,%.6f".format(Locale.US, lat, lng)

    /**
     * El cuerpo del SMS: la hora (24 h, `HH:mm`) y el enlace de Maps. En modo
     * [test] se antepone `PRUEBA · ` para que el destinatario sepa que es una
     * prueba del botón «Probar», no una caída real.
     *
     * [timeMs] es el instant (milisegundos) que se formatea en la zona horaria del
     * teléfono: la hora que lee el destinatario es la del rider.
     */
    fun sosText(lat: Double, lng: Double, timeMs: Long, test: Boolean = false): String {
        val time = SimpleDateFormat("HH:mm", Locale.US).format(Date(timeMs))
        val body = "KoveNav: posible caída a las $time. Ubicación: ${mapsLink(lat, lng)}"
        return if (test) "PRUEBA · $body" else body
    }

    /**
     * Enmascara un teléfono para el **log** (Todo T2.2: «teléfonos enmascarados»):
     * deja visibles los tres últimos dígitos y tapa el resto con `*`. Un número de
     * tres o menos dígitos se tapa por completo (`***`). Así el log de campo ayuda
     * a diagnosticar sin publicar el número entero de un contacto.
     */
    fun maskPhone(phone: String): String {
        if (phone.length <= 3) return "***"
        return "*".repeat(phone.length - 3) + phone.takeLast(3)
    }
}