package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.Item
import es.penlopjo.kovenav.core.ItemState
import es.penlopjo.kovenav.core.Maintenance
import es.penlopjo.kovenav.core.RideFix
import es.penlopjo.kovenav.core.StoreData
import es.penlopjo.kovenav.core.Telemetry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Todo T2.7: la regla **pura** del mantenimiento — los elementos nacen sin intervalos
 *  inventados, el progreso y el estado siguen al odómetro, el «hecho hoy» registra km y día, la
 *  reconciliación del BLE **no cuenta doble** los km del hueco GPS, el odómetro efectivo manda la
 *  lectura en vivo con BLE y la base más GPS sin él, y el paso GPS descarta saltos, fantasmas y
 *  precisión mala. Los umbrales (80 %, filtros del paso) se ajustan en campo ([campo]). */
class MaintenanceTest {

    private fun item(
        name: String = "Cadena",
        intervalKm: Double,
        lastDoneKm: Double = 0.0,
        lastDoneDay: String = "",
    ) = Item(name, intervalKm, lastDoneKm, lastDoneDay)

    private fun fix(lat: Double, lng: Double, speedMps: Float = 10f, accuracyM: Float = 5f) =
        RideFix(lat, lng, speedMps, 0f, accuracyM, 0L)

    @Test
    fun `defaults have no invented intervals`() {
        assertEquals(listOf("Cadena", "Aceite", "Neumáticos"), Maintenance.DEFAULTS.map { it.name })
        assertEquals(listOf(0.0), Maintenance.DEFAULTS.map { it.intervalKm }.distinct())
    }

    @Test
    fun `progress and state are null and unknown without interval`() {
        val i = item(intervalKm = 0.0)
        assertNull(Maintenance.progress(i, 500.0))
        assertEquals(ItemState.UNKNOWN, Maintenance.state(i, 500.0))
    }

    @Test
    fun `progress and state follow the odometer`() {
        val i = item(intervalKm = 1000.0)
        assertEquals(0.5, Maintenance.progress(i, 500.0)!!, 1e-9)
        assertEquals(ItemState.OK, Maintenance.state(i, 500.0))
        // El borde exacto del 80 % ya es «pronto».
        assertEquals(ItemState.DUE_SOON, Maintenance.state(i, 800.0))
        assertEquals(ItemState.DUE, Maintenance.state(i, 1000.0))
        assertEquals(1.0, Maintenance.progress(i, 1500.0)!!, 1e-9) // con tope
        assertEquals(ItemState.DUE, Maintenance.state(i, 1500.0))
    }

    @Test
    fun `sinceLastDone never goes negative`() {
        val i = item(intervalKm = 1000.0, lastDoneKm = 900.0)
        assertEquals(0.0, Maintenance.sinceLastDone(i, 850.0), 1e-9)
        assertEquals(50.0, Maintenance.sinceLastDone(i, 950.0), 1e-9)
    }

    @Test
    fun `markDone records odometer and day`() {
        val items = listOf(item(intervalKm = 1000.0), item("Aceite", 0.0))
        val out = Maintenance.markDone(items, "Cadena", 1234.5, "2026-12-23")
        assertEquals(1234.5, out[0].lastDoneKm, 1e-9)
        assertEquals("2026-12-23", out[0].lastDoneDay)
        assertEquals(0.0, out[1].lastDoneKm, 1e-9) // el resto no se toca
    }

    @Test
    fun `setInterval clamps negatives`() {
        val out = Maintenance.setInterval(listOf(item(intervalKm = 0.0)), "Cadena", -5.0)
        assertEquals(0.0, out[0].intervalKm, 1e-9)
    }

    @Test
    fun `addItem ignores duplicates`() {
        val items = Maintenance.addItem(Maintenance.DEFAULTS, "Cadena")
        assertEquals(3, items.size)
        val next = Maintenance.addItem(items, "Filtro")
        assertEquals(4, next.size)
        assertEquals("Filtro", next[3].name)
    }

    @Test
    fun `reconcile rebases and drops the gps counter`() {
        // Los 25 km del hueco ya están dentro del odómetro de la moto: no se cuentan doble.
        val (base, gps) = Maintenance.reconcile(1000.0, 25.0, 1030.0)
        assertEquals(1030.0, base, 1e-9)
        assertEquals(0.0, gps, 1e-9)
    }

    @Test
    fun `odoKm uses the live reading with BLE, base plus gps without`() {
        assertEquals(Telemetry.bikeKm(12345), Maintenance.odoKm(true, 12345, 1000.0, 5.0), 1e-9)
        // Sin BLE: la base persistida más los km GPS del hueco.
        assertEquals(1005.0, Maintenance.odoKm(false, 12345, 1000.0, 5.0), 1e-9)
        // Conectado pero sin lectura de odómetro: tampoco hay lectura en vivo.
        assertEquals(1000.0, Maintenance.odoKm(true, -1, 1000.0, 0.0), 1e-9)
    }

    @Test
    fun `gpsStep skips jumps, ghosts and bad accuracy`() {
        assertEquals(0.0, Maintenance.gpsStepKm(null, fix(40.0, 0.0)), 1e-9)
        val prev = 40.0 to 0.0
        // ~670 m entre fixes: salto de GPS, no km recorrido.
        assertEquals(0.0, Maintenance.gpsStepKm(prev, fix(40.006, 0.0)), 1e-9)
        // Velocidad espuria (60 m/s ≈ 216 km/h para una 800X de trail).
        assertEquals(0.0, Maintenance.gpsStepKm(prev, fix(40.0, 0.006, speedMps = 60f)), 1e-9)
        // Precisión mala: el fix no manda.
        assertEquals(0.0, Maintenance.gpsStepKm(prev, fix(40.0, 0.0001, accuracyM = 80f)), 1e-9)
        // Paso normal: 0,00018° de latitud ≈ 20 m.
        val step = Maintenance.gpsStepKm(prev, fix(40.00018, 0.0))
        assertEquals(0.02, step, 0.001)
    }

    @Test
    fun `encode decode round-trips items and counters`() {
        val data = StoreData(
            listOf(Item("Cadena", 500.0, 1200.0, "2026-12-01"), Item("Aceite", 0.0, 0.0, "")),
            1234.5,
            12.25,
        )
        val back = Maintenance.decode(Maintenance.encode(data))
        assertEquals(data.items, back.items)
        assertEquals(1234.5, back.baseKm, 1e-9)
        assertEquals(12.25, back.gpsKm, 1e-9)
    }

    @Test
    fun `decode of missing or corrupt file falls back to defaults`() {
        assertEquals(Maintenance.DEFAULTS, Maintenance.decode(null).items)
        assertEquals(Maintenance.DEFAULTS, Maintenance.decode("{corrupt").items)
        assertEquals(0.0, Maintenance.decode("{corrupt").baseKm, 1e-9)
    }
}