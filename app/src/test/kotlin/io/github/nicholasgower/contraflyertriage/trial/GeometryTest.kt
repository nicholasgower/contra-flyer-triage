package io.github.nicholasgower.contraflyertriage.trial

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GeometryTest {
    private val table = TablePlane(Vec3(0f, 0f, 0f), Vec3(0f, 1f, 0f))

    /** Half a meter above the table, looking straight down, with the image's top toward -Z. */
    private val above = CameraView(
        floatArrayOf(1f, 0f, 0f, 0f, 0f, 0f, -1f, 0f, 0f, 1f, 0f, 0f, 0f, 0.5f, 0f, 1f),
        fx = 1000f, fy = 1000f, cx = 960f, cy = 540f,
    )

    private fun assertNear(expected: Vec3, actual: Vec3?) =
        assertEquals(0f, (expected - checkNotNull(actual)).length, 1e-4f)

    @Test
    fun `the image center lands directly below the camera`() {
        assertNear(Vec3(0f, 0f, 0f), above.onPlane(Vec2(960f, 540f), table))
    }

    @Test
    fun `a pixel right of and above the center lands to the right and farther away`() {
        assertNear(Vec3(0.1f, 0f, -0.05f), above.onPlane(Vec2(1160f, 440f), table))
    }

    @Test
    fun `a camera facing away never meets the table`() {
        val up = CameraView(
            floatArrayOf(1f, 0f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, -1f, 0f, 0f, 0f, 0.5f, 0f, 1f),
            1000f, 1000f, 960f, 540f,
        )
        assertNull(up.onPlane(Vec2(960f, 540f), table))
    }

    @Test
    fun `turned points map back to the original image`() {
        // The top left corner of a 1920 x 1080 image ends up here after each clockwise turn.
        assertEquals(Vec2(0f, 0f), unrotate(Vec2(0f, 0f), 0, 1920, 1080))
        assertEquals(Vec2(0f, 0f), unrotate(Vec2(1080f, 0f), 90, 1920, 1080))
        assertEquals(Vec2(0f, 0f), unrotate(Vec2(1920f, 1080f), 180, 1920, 1080))
        assertEquals(Vec2(0f, 0f), unrotate(Vec2(0f, 1920f), 270, 1920, 1080))
    }

    @Test
    fun `clip space maps to view pixels with y down`() {
        val identity = FloatArray(16) { if (it % 5 == 0) 1f else 0f }
        assertEquals(Vec2(540f, 1200f), toScreen(Vec3(0f, 0f, 0f), identity, 1080, 2400))
        assertEquals(Vec2(1080f, 0f), toScreen(Vec3(1f, 1f, 0f), identity, 1080, 2400))
    }
}
