package es.penlopjo.kovenav.ui.theme

import androidx.compose.ui.graphics.toArgb
import org.junit.Assert.assertEquals
import org.junit.Test

class GuidanceArrowInkTest {
    @Test
    fun `guidance arrow is black on yellow`() {
        assertEquals(0xFF000000.toInt(), GuidanceArrowInk.toArgb())
        assertEquals(0xFFFFFF00.toInt(), CartYellow.toArgb())
    }
}
