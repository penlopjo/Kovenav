package es.penlopjo.kovenav.ride

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.telephony.SmsManager
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.SosMessage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Todo T2.2 · paso 2c-2: el **pegamento Android** del envío del SMS de SOS. La
 * lógica pura del texto vive en [SosMessage] (testeable en JVM); aquí está lo que
 * exige Android: el `SmsManager`, el permiso `SEND_SMS` y los contactos.
 *
 * **Hasta 3 contactos** (Todo T2.2), guardados en `SharedPreferences` como texto
 * (`teléfono[nombre]` por línea) — [JsonSmall] sólo parsea, no serializa, y para
 * tres líneas no hace falta un formato más grande. El selector del sistema que
 * los elige vive en la UI de Ajustes (paso 2d); aquí está el almacén y el envío.
 *
 * **Teléfonos enmascarados en el log** ([SosMessage.maskPhone]): el log de campo
 * diagnostica sin publicar el número entero de un contacto.
 *
 * El permiso `SEND_SMS` se comprueba aquí; **pedirlo** es cosa de la UI (paso
 * 2d), porque un servicio no puede abrir la ventana de permisos en tiempo de
 * ejecución. Sin permiso o sin contactos, [sendSms] registra y devuelve `false`
 * (no lanza): un SOS que no puede salir no debe tumbar la cuenta atrás.
 */
object SosSender {

    private const val PREFS = "sos"
    private const val KEY_CONTACTS = "contacts"

    /** El máximo de contactos a los que se envía el SOS (Todo T2.2). */
    const val MAX_CONTACTS = 3

    /** Un contacto guardado: el teléfono y, opcional, el nombre para la UI. */
    data class Contact(val phone: String, val name: String = "")

    private val _contacts = MutableStateFlow<List<Contact>>(emptyList())

    /** Los contactos guardados, reactivos: la UI de Ajustes lee de aquí el recount y la
     *  lista, así que añadir un contacto con el selector se refleja sin recargar la carta. */
    val contacts: StateFlow<List<Contact>> = _contacts.asStateFlow()

    /** Carga los contactos guardados en [contacts] al arrancar (lo llama `KoveNavApplication`). */
    fun load(context: Context) {
        _contacts.value = loadContacts(context)
    }

    /** Lee los contactos guardados (como mucho [MAX_CONTACTS]). Línea vacía o de
     *  teléfono vacío se descartan; un prefs corrupto da lista vacía, no un crash. */
    fun loadContacts(context: Context): List<Contact> {
        val raw = runCatching {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(KEY_CONTACTS, "").orEmpty()
        }.getOrDefault("")
        if (raw.isBlank()) return emptyList()
        return raw.split("\n").mapNotNull { line ->
            val parts = line.split("\t")
            val phone = parts[0].trim()
            if (phone.isEmpty()) null else Contact(phone, parts.getOrNull(1).orEmpty())
        }.take(MAX_CONTACTS)
    }

    /** Guarda como mucho [MAX_CONTACTS] contactos (el selector recorta el sobrante) y
     *  refresca [contacts] para que la UI los vea al momento. */
    fun saveContacts(context: Context, contacts: List<Contact>) {
        val trimmed = contacts.take(MAX_CONTACTS)
        val raw = trimmed.joinToString("\n") { c ->
            if (c.name.isBlank()) c.phone else "${c.phone}\t${c.name}"
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit { putString(KEY_CONTACTS, raw) }
        _contacts.value = trimmed
    }

    /**
     * Envía el SMS de SOS a los contactos guardados. Devuelve si se envió a al
     * menos uno: `false` si no hay contactos, falta el permiso `SEND_SMS` o el
     * teléfono no trae `SmsManager`. [test] marca el mensaje como `PRUEBA`
     * ([SosMessage.sosText]); el botón «Probar» (paso 2d) manda `test = true`.
     */
    fun sendSms(context: Context, lat: Double, lng: Double, test: Boolean): Boolean {
        val contacts = loadContacts(context)
        if (contacts.isEmpty()) {
            KoveLog.add("sos", "SOS sin enviar: no hay contactos guardados")
            return false
        }
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.SEND_SMS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            KoveLog.add("sos", "SOS sin enviar: falta el permiso SEND_SMS")
            return false
        }
        val sms = context.getSystemService(SmsManager::class.java)
        if (sms == null) {
            KoveLog.add("sos", "SOS sin enviar: el teléfono no trae SmsManager")
            return false
        }
        val text = SosMessage.sosText(lat, lng, System.currentTimeMillis(), test)
        var sent = 0
        for (c in contacts) {
            val masked = SosMessage.maskPhone(c.phone)
            val ok = runCatching { sms.sendTextMessage(c.phone, null, text, null, null) }.isSuccess
            if (ok) sent++
            KoveLog.add(
                "sos",
                "${if (test) "PRUEBA · " else ""}SMS ${if (ok) "enviado" else "fallido"} a $masked",
            )
        }
        return sent > 0
    }
}