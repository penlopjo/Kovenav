package es.penlopjo.kovenav

import androidx.compose.ui.graphics.toArgb
import es.penlopjo.kovenav.core.TrackAlpha
import es.penlopjo.kovenav.core.TrackColor
import es.penlopjo.kovenav.core.TrackStyle
import es.penlopjo.kovenav.core.TrackWidth
import es.penlopjo.kovenav.ui.TrackStyles
import es.penlopjo.kovenav.ui.theme.CartBrown
import es.penlopjo.kovenav.ui.theme.CartCyan
import es.penlopjo.kovenav.ui.theme.CartWhite
import es.penlopjo.kovenav.ui.theme.DangerRed
import es.penlopjo.kovenav.ui.theme.RouteYellow
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

/** Todo Fase D, D5: la mesa de estilos de las tracks se fija una vez. Los cinco colores salen de
 *  `Color.kt` (norma dura 1: ningún literal de paleta), los tres grosores son la mesa de
 *  `KoveStroke` (TRAIL 6, ROUTE 8, ROUTE_CASING 14) y la transparencia se aplica como el
 *  porcentaje del token. El test JVM camina la mesa sin Android (`Color` es una value class). */
class TrackStylesTest {

    private fun style(color: TrackColor, alpha: TrackAlpha = TrackAlpha.SOLID, width: TrackWidth = TrackWidth.ROAD) =
        TrackStyle(color, width, alpha)

    @Test
    fun `los cinco colores salen de la mesa de Color kt`() {
        assertEquals(RouteYellow.toArgb(), TrackStyles.argbNoAlpha(TrackColor.ROAD))
        assertEquals(CartCyan.toArgb(), TrackStyles.argbNoAlpha(TrackColor.ACCENT))
        assertEquals(DangerRed.toArgb(), TrackStyles.argbNoAlpha(TrackColor.ALERT))
        assertEquals(CartWhite.toArgb(), TrackStyles.argbNoAlpha(TrackColor.INK))
        assertEquals(CartBrown.toArgb(), TrackStyles.argbNoAlpha(TrackColor.EARTH))
    }

    @Test
    fun `la transparencia se aplica como el porcentaje del token`() {
        // SOLID 100 % -> 255, SOFT 70 % -> 178, GHOST 40 % -> 102.
        val rgb = TrackStyles.argbNoAlpha(TrackColor.ROAD) and 0xFFFFFF
        assertEquals(0xFF shl 24 or rgb, TrackStyles.argb(style(TrackColor.ROAD, TrackAlpha.SOLID)))
        assertEquals(178 shl 24 or rgb, TrackStyles.argb(style(TrackColor.ROAD, TrackAlpha.SOFT)))
        assertEquals(102 shl 24 or rgb, TrackStyles.argb(style(TrackColor.ROAD, TrackAlpha.GHOST)))
    }

    @Test
    fun `los tres grosores son la mesa de KoveStroke`() {
        assertEquals(6f, TrackStyles.widthDp(TrackWidth.THIN), 0.0001f)
        assertEquals(8f, TrackStyles.widthDp(TrackWidth.ROAD), 0.0001f)
        assertEquals(14f, TrackStyles.widthDp(TrackWidth.BOLD), 0.0001f)
    }

    @Test
    fun `el discontinuo de la track es proporcional al grosor y no se confunde con la ruta`() {
        assertArrayEquals(floatArrayOf(24f, 16f), TrackStyles.dash(8f), 0.0001f)
        assertArrayEquals(floatArrayOf(48f, 32f), TrackStyles.dash(16f), 0.0001f)
    }
}