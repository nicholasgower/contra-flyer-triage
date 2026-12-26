package io.github.nicholasgower.contraflyertriage.trial

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PinsTest {
    private class FixedPin(override val position: Vec3) : Pin {
        override fun remove() = Unit
    }

    private val pins = Pins { FixedPin(it) }

    private fun see(vararg lines: Pair<String, Vec3>) =
        pins.update(lines.map { Sighting(it.first, it.second) }, pins.positions())

    @Test
    fun `a line read again reports its distance from the pin`() {
        assertTrue(see("December 4th" to Vec3(0f, 0f, 0f)).isEmpty())
        val offset = see("DECEMBER 4TH!" to Vec3(0.03f, 0f, 0.04f)).single()
        assertEquals(0.05f, offset.meters, 1e-6f)
        assertTrue(offset.isDate)
    }

    @Test
    fun `text printed twice is never measured`() {
        see("Contra Dance" to Vec3(0f, 0f, 0f))
        see("Contra Dance" to Vec3(0f, 0f, 0f), "Contra Dance" to Vec3(1f, 0f, 0f))
        assertTrue(see("Contra Dance" to Vec3(1f, 0f, 0f)).isEmpty())
        assertTrue(pins.all.isEmpty())
    }

    @Test
    fun `a misread in the same place does not add a second pin`() {
        see("December 4th" to Vec3(0f, 0f, 0f))
        see("Decernber 4th" to Vec3(0.002f, 0f, 0f))
        assertEquals(1, pins.all.size)
    }

    @Test
    fun `date lines are recognized`() {
        assertTrue(looksLikeDate("Friday, Dec. 4th"))
        assertTrue(looksLikeDate("Feb 26-28, 2027"))
        assertTrue(looksLikeDate("10/17"))
        assertFalse(looksLikeDate("Doors at 7:30"))
        assertFalse(looksLikeDate("Marching band 12"))
    }
}
