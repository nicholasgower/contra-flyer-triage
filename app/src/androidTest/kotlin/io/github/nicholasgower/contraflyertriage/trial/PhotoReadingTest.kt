package io.github.nicholasgower.contraflyertriage.trial

import android.graphics.BitmapFactory
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.mlkit.vision.common.InputImage
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Reads local photos copied to the app's "photos" folder. Skipped when there are none. */
@RunWith(AndroidJUnit4::class)
class PhotoReadingTest {
    @Test
    fun readsPhotos() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val photos = File(context.getExternalFilesDir(null), "photos").listFiles().orEmpty().sorted()
        assumeTrue("No local photos", photos.isNotEmpty())
        FrameReader().use { reader ->
            for (photo in photos) {
                val bitmap = checkNotNull(BitmapFactory.decodeFile(photo.path))
                val start = System.nanoTime()
                val lines = reader.readLines(InputImage.fromBitmap(bitmap, 0), 0, bitmap.width, bitmap.height)
                val ms = (System.nanoTime() - start) / 1_000_000
                Log.i(TAG, "${photo.name} ${bitmap.width}x${bitmap.height} $ms ms")
                lines.forEach { Log.i(TAG, "%.0f px %.0f deg | %s".format(it.heightPx, it.angle, it.text)) }
                assertTrue(photo.name, lines.isNotEmpty())
            }
        }
    }

    private companion object {
        const val TAG = "PhotoReading"
    }
}
