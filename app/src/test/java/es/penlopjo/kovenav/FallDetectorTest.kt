package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.FallDetector
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Todo T2.2: la máquina de estados **pura** de la detección de caída. Los
 * casos de la spec —baches, frenada, móvil caído del soporte, cancelación— y
 * los bordes de la ventana de sospecha (ventana completa, orientación que se
 *encierra, sensibilidad). El pegamento Android (acelerómetro, cuenta atrás,
 * SMS) vive en `ride/SosService.kt` y **no** se testea aquí.
 */
class FallDetectorTest {

    private fun sample(
        tMs: Long,
        accelG: Double = 1.0,
        speedKmh: Double = 0.0,
        tiltDeg: Double = 0.0,
    ) = FallDetector.Sample(tMs, accelG, speedKmh, tiltDeg)

    /** Un bache en marcha: el impacto llega con la bici rápida, el rider sigue. */
    @Test
    fun `an impact while riding is a pothole, not a fall`() {
        val d = FallDetector()
        assertEquals(FallDetector.State.IDLE, d.update(sample(0, accelG = 3.0, speedKmh = 40.0)))
        assertEquals(FallDetector.State.IDLE, d.update(sample(1000, speedKmh = 40.0)))
    }

    /** Un impacto fuerte con la bici parada abre la ventana de sospecha. */
    @Test
    fun `an impact while stopped opens the suspect window`() {
        val d = FallDetector()
        assertEquals(FallDetector.State.SUSPECT, d.update(sample(0, accelG = 3.0, speedKmh = 2.0)))
    }

    /** Una frenada fuerte sin pico de impacto no es una caída. */
    @Test
    fun `hard braking without an impact is not a fall`() {
        val d = FallDetector()
        // La velocidad baja de 40 a 0, pero sin pico de impacto (1,0 g = gravedad).
        assertEquals(FallDetector.State.IDLE, d.update(sample(0, accelG = 1.0, speedKmh = 40.0)))
        assertEquals(FallDetector.State.IDLE, d.update(sample(1000, accelG = 1.2, speedKmh = 10.0)))
        assertEquals(FallDetector.State.IDLE, d.update(sample(2000, accelG = 1.0, speedKmh = 0.0)))
    }

    /** El móvil caído del soporte **en marcha** no es una caída: impacto y orientación, pero la bici va rápida. */
    @Test
    fun `the phone falling off the mount while riding is not a fall`() {
        val d = FallDetector()
        assertEquals(
            FallDetector.State.IDLE,
            d.update(sample(0, accelG = 3.0, speedKmh = 35.0, tiltDeg = 70.0)),
        )
        assertEquals(FallDetector.State.IDLE, d.update(sample(1000, speedKmh = 35.0, tiltDeg = 70.0)))
    }

    /** Cualquier movimiento dentro de la ventana cancela la sospecha. */
    @Test
    fun `movement during the suspect window cancels`() {
        val d = FallDetector()
        d.update(sample(0, accelG = 3.0, speedKmh = 2.0)) // SUSPECT
        // El rider se mueve (recogió el móvil o se subió a la bici): la velocidad sube.
        assertEquals(FallDetector.State.IDLE, d.update(sample(5000, speedKmh = 10.0)))
    }

    /** 30 s parado **con** cambio de orientación: alarma. */
    @Test
    fun `thirty seconds still with an orientation change is an alarm`() {
        val d = FallDetector()
        d.update(sample(0, accelG = 3.0, speedKmh = 2.0)) // SUSPECT en t=0
        // 30 s sin moverse y la orientación cambia durante la ventana.
        assertEquals(FallDetector.State.ALARM, d.update(sample(30_000, speedKmh = 0.0, tiltDeg = 60.0)))
    }

    /** La alarma necesita la ventana completa de 30 s, no un segundo antes. */
    @Test
    fun `the alarm needs the full still window`() {
        val d = FallDetector()
        d.update(sample(0, accelG = 3.0, speedKmh = 2.0)) // SUSPECT en t=0
        // A los 29 s todavía no.
        assertEquals(FallDetector.State.SUSPECT, d.update(sample(29_000, speedKmh = 0.0, tiltDeg = 60.0)))
        // A los 30 s, sí.
        assertEquals(FallDetector.State.ALARM, d.update(sample(30_000, speedKmh = 0.0, tiltDeg = 60.0)))
    }

    /** Sin cambio de orientación, 30 s parado **no** suben la alarma (la bici aparada no es una caída). */
    @Test
    fun `no alarm without the orientation change`() {
        val d = FallDetector()
        d.update(sample(0, accelG = 3.0, speedKmh = 2.0)) // SUSPECT en t=0
        assertEquals(FallDetector.State.SUSPECT, d.update(sample(30_000, speedKmh = 0.0, tiltDeg = 0.0)))
    }

    /** El cambio de orientación se **encierra**: si vuelve a la normalidad, la alarma sigue Subiendo. */
    @Test
    fun `the orientation change latches`() {
        val d = FallDetector()
        // El impacto llega con la orientación ya cambiada (el móvil cayó con la bici).
        d.update(sample(0, accelG = 3.0, speedKmh = 2.0, tiltDeg = 60.0)) // SUSPECT, orientación encerrada
        // La orientación vuelve a la normalidad, pero el encendido se mantiene.
        d.update(sample(10_000, speedKmh = 0.0, tiltDeg = 0.0))
        // 30 s parado → alarma (la orientación se encerró en el impacto).
        assertEquals(FallDetector.State.ALARM, d.update(sample(30_000, speedKmh = 0.0, tiltDeg = 0.0)))
    }

    /** Cancelar devuelve a IDLE, tanto desde la sospecha como desde la alarma. */
    @Test
    fun `cancel returns to idle from suspect and from alarm`() {
        val d = FallDetector()
        d.update(sample(0, accelG = 3.0, speedKmh = 2.0)) // SUSPECT
        d.cancel()
        assertEquals(FallDetector.State.IDLE, d.state)
        // Y desde ALARM también.
        d.update(sample(1000, accelG = 3.0, speedKmh = 2.0)) // SUSPECT
        d.update(sample(31_000, speedKmh = 0.0, tiltDeg = 60.0)) // ALARM
        d.cancel()
        assertEquals(FallDetector.State.IDLE, d.state)
    }

    /** La sensibilidad baja el umbral de impacto: con 2.0, un impacto de 1,5 g ya se detecta. */
    @Test
    fun `sensitivity lowers the impact threshold`() {
        // Con sensibilidad 1.0 el umbral es 2,5 g: un impacto de 1,5 g no cuenta.
        val normal = FallDetector()
        assertEquals(FallDetector.State.IDLE, normal.update(sample(0, accelG = 1.5, speedKmh = 2.0)))
        // Con sensibilidad 2.0 el umbral es 1,25 g: el mismo impacto sí abre la ventana.
        val sensitive = FallDetector(FallDetector.Config(sensitivity = 2.0))
        assertEquals(FallDetector.State.SUSPECT, sensitive.update(sample(0, accelG = 1.5, speedKmh = 2.0)))
    }

    /** El campo 2026-12-28: manipular el teléfono con la bici parada no puede subir la alarma.
     *  Sacudir cada 5 s reinicia la ventana de quietud y nunca llega a cumplirse. */
    @Test
    fun `handling the phone keeps the still window from finishing`() {
        val d = FallDetector()
        d.update(sample(0, accelG = 3.0, speedKmh = 0.0, tiltDeg = 60.0)) // SUSPECT
        var t = 5_000L
        while (t <= 60_000L) {
            assertEquals(
                FallDetector.State.SUSPECT,
                d.update(sample(t, accelG = 2.2, speedKmh = 0.0, tiltDeg = 60.0)),
            )
            t += 5_000L
        }
    }

    /** Una sacudida reinicia la ventana, pero una caída que vuelve a quietud sube la alarma
     *  30 s después de la última sacudida (el móvil se acomodó tras caer). */
    @Test
    fun `the quiet window restarts after a shake and still alarms`() {
        val d = FallDetector()
        d.update(sample(0, accelG = 3.0, speedKmh = 0.0, tiltDeg = 60.0)) // SUSPECT
        d.update(sample(20_000, speedKmh = 0.0, tiltDeg = 60.0)) // quieto
        d.update(sample(25_000, accelG = 2.2, speedKmh = 0.0, tiltDeg = 60.0)) // sacudida: reinicia
        assertEquals(FallDetector.State.SUSPECT, d.update(sample(50_000, speedKmh = 0.0, tiltDeg = 60.0)))
        assertEquals(FallDetector.State.ALARM, d.update(sample(55_000, speedKmh = 0.0, tiltDeg = 60.0)))
    }

    /** La vibración dentro de la banda de quietud (0,2 g alrededor de 1 g) no reinicia la
     *  ventana: el móvil caído sobre la bici vibrando sigue siendo una caída. */
    @Test
    fun `vibration inside the quiet band does not restart the window`() {
        val d = FallDetector()
        d.update(sample(0, accelG = 3.0, speedKmh = 0.0, tiltDeg = 60.0)) // SUSPECT
        assertEquals(
            FallDetector.State.ALARM,
            d.update(sample(30_000, accelG = 1.2, speedKmh = 0.0, tiltDeg = 60.0)),
        )
    }
}