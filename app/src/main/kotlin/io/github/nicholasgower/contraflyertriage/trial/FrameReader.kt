package io.github.nicholasgower.contraflyertriage.trial

import android.media.Image
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import org.opencv.android.OpenCVLoader
import kotlin.math.hypot

/** An unrotated NV21 image. The first width x height bytes are brightness. */
class Nv21(val bytes: ByteArray, val width: Int, val height: Int)

/** A line of text. Corners are pixels in the original image, clockwise from the text's top left. */
class ReadLine(val text: String, val corners: List<Vec2>, val confidence: Float, val angle: Float) {
    val center = Vec2(corners.map { it.x }.average().toFloat(), corners.map { it.y }.average().toFloat())
    val heightPx = hypot(corners[0].x - corners[3].x, corners[0].y - corners[3].y)
}

class Reading(val lines: List<ReadLine>, val quads: List<List<Vec2>>, val textMs: Long, val quadMs: Long)

/** Reads text and finds paper edges. Call from one background thread. */
class FrameReader : AutoCloseable {
    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    private val quadFinder: QuadFinder

    init {
        check(OpenCVLoader.initLocal()) { "OpenCV did not load" }
        quadFinder = QuadFinder()
    }

    fun read(image: Nv21, rotation: Int): Reading {
        val start = System.nanoTime()
        val input = InputImage.fromByteArray(
            image.bytes, image.width, image.height, rotation, InputImage.IMAGE_FORMAT_NV21,
        )
        val lines = readLines(input, rotation, image.width, image.height)
        val middle = System.nanoTime()
        val quads = quadFinder.find(image.bytes, image.width, image.height)
        val end = System.nanoTime()
        return Reading(lines, quads, (middle - start) / 1_000_000, (end - middle) / 1_000_000)
    }

    fun readLines(input: InputImage, rotation: Int, width: Int, height: Int): List<ReadLine> =
        Tasks.await(recognizer.process(input)).textBlocks.flatMap { it.lines }.mapNotNull { line ->
            val corners = line.cornerPoints ?: return@mapNotNull null
            ReadLine(
                line.text,
                corners.map { unrotate(Vec2(it.x.toFloat(), it.y.toFloat()), rotation, width, height) },
                line.confidence,
                line.angle,
            )
        }

    override fun close() = recognizer.close()
}

/** Copies a YUV_420_888 camera image so that the camera buffer can be released at once. */
fun Image.toNv21(): Nv21 {
    val out = ByteArray(width * height * 3 / 2)
    val (yPlane, uPlane, vPlane) = planes
    val y = yPlane.buffer.duplicate()
    for (row in 0 until height) {
        y.position(row * yPlane.rowStride)
        y.get(out, row * width, width)
    }
    val u = uPlane.buffer.duplicate()
    val v = vPlane.buffer.duplicate()
    var i = width * height
    for (row in 0 until height / 2) {
        for (column in 0 until width / 2) {
            out[i++] = v.get(row * vPlane.rowStride + column * vPlane.pixelStride)
            out[i++] = u.get(row * uPlane.rowStride + column * uPlane.pixelStride)
        }
    }
    return Nv21(out, width, height)
}
