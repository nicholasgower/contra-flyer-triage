package io.github.nicholasgower.contraflyertriage.trial

import android.content.Context
import android.graphics.ImageFormat
import android.graphics.Rect
import android.graphics.YuvImage
import android.os.SystemClock
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/** Writes measurements, one JSON object per line, and sample frames to the app's own folder. */
class TrialLog(context: Context) : AutoCloseable {
    private val worker = Executors.newSingleThreadExecutor()
    private val folder = File(
        context.getExternalFilesDir(null),
        "trial/" + SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date()),
    ).apply { mkdirs() }
    private val writer = File(folder, "log.jsonl").bufferedWriter()

    @Volatile
    var test = "none"

    fun write(kind: String, vararg fields: Pair<String, Any?>) {
        val entry = JSONObject().put("t", SystemClock.elapsedRealtime()).put("kind", kind).put("test", test)
        fields.forEach { (name, value) -> entry.put(name, clean(value)) }
        worker.execute {
            writer.appendLine(entry.toString())
            writer.flush()
        }
    }

    fun save(image: Nv21): String {
        val name = "frame-${SystemClock.elapsedRealtime()}.jpg"
        worker.execute {
            File(folder, name).outputStream().use {
                YuvImage(image.bytes, ImageFormat.NV21, image.width, image.height, null)
                    .compressToJpeg(Rect(0, 0, image.width, image.height), 92, it)
            }
        }
        return name
    }

    fun save(jpeg: ByteArray): String {
        val name = "closeup-${SystemClock.elapsedRealtime()}.jpg"
        worker.execute { File(folder, name).writeBytes(jpeg) }
        return name
    }

    override fun close() {
        worker.execute(writer::close)
        worker.shutdown()
    }

    private fun clean(value: Any?): Any = when (value) {
        null -> JSONObject.NULL
        is Float -> if (value.isFinite()) Math.round(value * 10_000.0) / 10_000.0 else JSONObject.NULL
        is Vec3 -> JSONArray(listOf(clean(value.x), clean(value.y), clean(value.z)))
        is Vec2 -> JSONArray(listOf(Math.round(value.x), Math.round(value.y)))
        is Map<*, *> -> JSONObject().also { o -> value.forEach { (k, v) -> o.put(k.toString(), clean(v)) } }
        is List<*> -> JSONArray(value.map(::clean))
        else -> value
    }
}
