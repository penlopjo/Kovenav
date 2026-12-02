package es.penlopjo.kovenav.mirror

import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TftDebugDumpTest {
    @Test
    fun snapshotSurvivesFrameMutationAndDuplicateFrameIsNotWrittenAgain() {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(target.cacheDir, "tft-debug-dump-test")
        check(directory.mkdirs() || directory.isDirectory)
        val context = object : ContextWrapper(target) {
            override fun getExternalFilesDir(type: String?): File = directory
        }
        val file = File(directory, "tft_paint_debug.png")
        val bitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        try {
            bitmap.eraseColor(Color.RED)
            val dump = TftDebugDump(context)
            dump.capture(bitmap, 300)
            bitmap.eraseColor(Color.BLUE)
            val deadline = SystemClock.uptimeMillis() + 10_000
            var result: Bitmap? = null
            while (result == null && SystemClock.uptimeMillis() < deadline) {
                if (file.isFile) result = BitmapFactory.decodeFile(file.path)
                if (result == null) Thread.sleep(25)
            }
            assertNotNull("PNG was not saved", result)
            assertEquals(Color.RED, result!!.getPixel(0, 0))
            result.recycle()
            val modified = file.lastModified()
            dump.capture(bitmap, 300)
            Thread.sleep(250)
            assertEquals(modified, file.lastModified())
        } finally {
            bitmap.recycle()
            if (file.exists()) check(file.delete())
            check(directory.delete())
        }
    }
}
