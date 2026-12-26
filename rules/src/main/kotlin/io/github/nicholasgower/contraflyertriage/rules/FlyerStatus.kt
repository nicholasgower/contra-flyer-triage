package io.github.nicholasgower.contraflyertriage.rules

/** What to do with a flyer. A flyer that has not been scanned has no status. */
enum class FlyerStatus {
    /** The last event day has passed. */
    TOSS,

    /** The last event day is today or within the next six days. */
    SOON,

    /** The last event day is at least seven days away. */
    KEEP,

    /** The date is missing, unclear or part of a recurring series, so a person must look. */
    CHECK,
}
