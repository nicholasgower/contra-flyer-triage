package io.github.nicholasgower.contraflyertriage.trial

import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfPoint
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Point
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max

/** Finds four-sided shapes that could be sheets of paper. */
class QuadFinder {
    /** [luma] holds one brightness byte per pixel. Corners are in pixels of the original image. */
    fun find(luma: ByteArray, width: Int, height: Int): List<List<Vec2>> {
        val full = Mat(height, width, CvType.CV_8UC1)
        val image = Mat()
        val edges = Mat()
        val hierarchy = Mat()
        val kernel = Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(3.0, 3.0))
        val contours = mutableListOf<MatOfPoint>()
        try {
            full.put(0, 0, luma, 0, width * height)
            val scale = max(width, height) / WORK_SIZE
            Imgproc.resize(full, image, Size(width / scale, height / scale), 0.0, 0.0, Imgproc.INTER_AREA)
            Imgproc.GaussianBlur(image, image, Size(5.0, 5.0), 0.0)
            Imgproc.Canny(image, edges, 30.0, 90.0)
            Imgproc.dilate(edges, edges, kernel)
            Imgproc.findContours(edges, contours, hierarchy, Imgproc.RETR_LIST, Imgproc.CHAIN_APPROX_SIMPLE)
            val minArea = image.width() * image.height() * MIN_AREA_SHARE
            return contours
                .mapNotNull { quad(it, minArea) }
                .sortedByDescending { it.area }
                .fold(emptyList<Quad>()) { kept, q -> if (kept.any { it.matches(q) }) kept else kept + q }
                .take(MAX_QUADS)
                .map { q -> q.corners.map { Vec2((it.x * scale).toFloat(), (it.y * scale).toFloat()) } }
        } finally {
            contours.forEach(Mat::release)
            listOf(full, image, edges, hierarchy, kernel).forEach(Mat::release)
        }
    }

    private class Quad(val corners: List<Point>, val area: Double) {
        private val center = Point(corners.sumOf { it.x } / 4, corners.sumOf { it.y } / 4)

        /** True for the inner and outer outline of the same edge. */
        fun matches(o: Quad) =
            hypot(center.x - o.center.x, center.y - o.center.y) < 8 && o.area > area * 0.8
    }

    private fun quad(contour: MatOfPoint, minArea: Double): Quad? {
        if (Imgproc.contourArea(contour) < minArea) return null
        val curve = MatOfPoint2f(*contour.toArray())
        val approx = MatOfPoint2f()
        try {
            Imgproc.approxPolyDP(curve, approx, 0.02 * Imgproc.arcLength(curve, true), true)
            val corners = approx.toArray().toList()
            val shape = MatOfPoint(*corners.toTypedArray())
            val convex = corners.size == 4 && Imgproc.isContourConvex(shape)
            shape.release()
            if (!convex || corners.indices.any { abs(cosine(corners, it)) > MAX_CORNER_COSINE }) return null
            return Quad(corners, Imgproc.contourArea(approx))
        } finally {
            curve.release()
            approx.release()
        }
    }

    private fun cosine(c: List<Point>, i: Int): Double {
        val a = c[(i + 3) % 4]
        val b = c[(i + 1) % 4]
        val ax = a.x - c[i].x
        val ay = a.y - c[i].y
        val bx = b.x - c[i].x
        val by = b.y - c[i].y
        return (ax * bx + ay * by) / (hypot(ax, ay) * hypot(bx, by) + 1e-9)
    }

    private companion object {
        const val WORK_SIZE = 960.0
        const val MIN_AREA_SHARE = 0.004
        const val MAX_CORNER_COSINE = 0.5
        const val MAX_QUADS = 40
    }
}
