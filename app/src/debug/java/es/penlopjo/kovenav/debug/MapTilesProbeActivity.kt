package es.penlopjo.kovenav.debug

import android.app.Activity
import android.graphics.Bitmap
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup.LayoutParams
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.compose.ui.graphics.toArgb
import es.penlopjo.kovenav.ui.theme.CartDarkGray
import es.penlopjo.kovenav.ui.theme.CartWhite
import es.penlopjo.kovenav.ui.theme.KoveSp
import es.penlopjo.kovenav.ui.theme.KoveSpace

/** A temporary instrumented-test display, never a rider-facing map. */
class MapTilesProbeActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    fun show(frame: Bitmap, attribution: String) {
        val padding = (KoveSpace.SM * resources.displayMetrics.density).toInt()
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(CartDarkGray.toArgb())
        }
        val image = ImageView(this).apply {
            setImageBitmap(frame)
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = "Mapa de prueba"
        }
        container.addView(image, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        fun credit(text: String) = TextView(this).apply {
            this.text = text
            textSize = KoveSp.META
            setTextColor(CartWhite.toArgb())
            setPadding(padding, 0, padding, 0)
            gravity = Gravity.END
        }
        container.addView(credit("Google Maps"))
        container.addView(credit(attribution))
        setContentView(container)
    }
}
