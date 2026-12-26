package io.github.nicholasgower.contraflyertriage.trial

/** A place on the table that something holds steady, such as an ARCore anchor. */
interface Pin {
    /** Current position, or null while it is not tracked. */
    val position: Vec3?
    fun remove()
}

/** Where a printed line was seen in one frame. */
class Sighting(val text: String, val position: Vec3)

class PinnedLine(val text: String, val isDate: Boolean, val pin: Pin)

class Offset(val key: String, val isDate: Boolean, val meters: Float)

/**
 * Pins printed lines to the table, then measures how far each line has moved from its pin
 * when it is read again.
 */
class Pins(private val place: (Vec3) -> Pin?) {
    private val pinned = LinkedHashMap<String, PinnedLine>()
    private val repeated = HashSet<String>()

    val all: Collection<PinnedLine> get() = pinned.values

    fun positions(): Map<String, Vec3> =
        pinned.mapNotNull { (key, line) -> line.pin.position?.let { key to it } }.toMap()

    /** [positionsThen] must hold the pin positions from the moment the frame was taken. */
    fun update(sightings: List<Sighting>, positionsThen: Map<String, Vec3>): List<Offset> {
        val byKey = sightings.groupBy { lineKey(it.text) }.filterKeys { it.length >= MIN_KEY }
        // The same words printed twice cannot be told apart, so they are useless for measuring.
        for (key in byKey.filterValues { it.size > 1 }.keys) {
            repeated += key
            pinned.remove(key)?.pin?.remove()
        }
        val offsets = mutableListOf<Offset>()
        for ((key, seen) in byKey) {
            if (key in repeated) continue
            val sighting = seen.single()
            val known = pinned[key]
            if (known == null) {
                add(key, sighting)
            } else {
                positionsThen[key]?.let { offsets += Offset(key, known.isDate, (sighting.position - it).length) }
            }
        }
        return offsets
    }

    fun clear() {
        pinned.values.forEach { it.pin.remove() }
        pinned.clear()
        repeated.clear()
    }

    private fun add(key: String, sighting: Sighting) {
        val isDate = looksLikeDate(sighting.text)
        val limit = if (isDate) MAX_DATES else MAX_OTHERS
        if (pinned.values.count { it.isDate == isDate } >= limit) return
        // A misread of a line that is already pinned lands in the same place.
        if (positions().values.any { (it - sighting.position).length < SAME_LINE_METERS }) return
        place(sighting.position)?.let { pinned[key] = PinnedLine(sighting.text, isDate, it) }
    }

    private companion object {
        const val MIN_KEY = 6
        const val MAX_DATES = 60
        const val MAX_OTHERS = 40
        const val SAME_LINE_METERS = 0.008f
    }
}
