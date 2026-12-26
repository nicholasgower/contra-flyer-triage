package io.github.nicholasgower.contraflyertriage.trial

import kotlin.math.abs
import kotlin.math.sqrt

data class Vec2(val x: Float, val y: Float)

data class Vec3(val x: Float, val y: Float, val z: Float) {
    operator fun plus(o: Vec3) = Vec3(x + o.x, y + o.y, z + o.z)
    operator fun minus(o: Vec3) = Vec3(x - o.x, y - o.y, z - o.z)
    operator fun times(s: Float) = Vec3(x * s, y * s, z * s)
    infix fun dot(o: Vec3) = x * o.x + y * o.y + z * o.z
    val length get() = sqrt(this dot this)
}

data class TablePlane(val point: Vec3, val normal: Vec3)

/** The camera at the moment an image was taken. [pose] is a column-major camera-to-world matrix. */
class CameraView(
    val pose: FloatArray,
    val fx: Float,
    val fy: Float,
    val cx: Float,
    val cy: Float,
) {
    val position get() = Vec3(pose[12], pose[13], pose[14])

    /** World direction through an image pixel. ARCore cameras look along -Z with +Y up. */
    fun direction(pixel: Vec2): Vec3 {
        val x = (pixel.x - cx) / fx
        val y = -(pixel.y - cy) / fy
        return Vec3(
            pose[0] * x + pose[4] * y - pose[8],
            pose[1] * x + pose[5] * y - pose[9],
            pose[2] * x + pose[6] * y - pose[10],
        )
    }

    /** Where the ray through [pixel] meets [plane], or null if it never does. */
    fun onPlane(pixel: Vec2, plane: TablePlane): Vec3? {
        val direction = direction(pixel)
        val slope = direction dot plane.normal
        if (abs(slope) < 1e-4f) return null
        val t = ((plane.point - position) dot plane.normal) / slope
        return if (t > 0) position + direction * t else null
    }
}

/**
 * Converts a point in an image that was turned [degrees] clockwise back to a pixel
 * in the original [width] x [height] image.
 */
fun unrotate(p: Vec2, degrees: Int, width: Int, height: Int): Vec2 = when (degrees) {
    90 -> Vec2(p.y, height - p.x)
    180 -> Vec2(width - p.x, height - p.y)
    270 -> Vec2(width - p.y, p.x)
    else -> p
}

/** Projects a world point to view pixels using a column-major view-projection matrix. */
fun toScreen(p: Vec3, viewProjection: FloatArray, width: Int, height: Int): Vec2? {
    val m = viewProjection
    val w = m[3] * p.x + m[7] * p.y + m[11] * p.z + m[15]
    if (w <= 0) return null
    val x = (m[0] * p.x + m[4] * p.y + m[8] * p.z + m[12]) / w
    val y = (m[1] * p.x + m[5] * p.y + m[9] * p.z + m[13]) / w
    return Vec2((x + 1) / 2 * width, (1 - y) / 2 * height)
}
