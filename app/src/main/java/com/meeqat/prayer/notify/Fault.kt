package com.meeqat.prayer.notify

/**
 * A breadcrumb marker used at the start of a fragile path (the notification publish, for example).
 *
 * It exists so a stack trace or a log reader can tell which path was entered; it changes no state and
 * throws nothing. v31 has no class of this name, so nothing in the shipped build depends on it.
 */
object Fault {
    fun at(tag: String) {
        // Marker only: intentionally empty.
    }
}
