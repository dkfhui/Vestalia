package com.dkfhui.vestalia.alerts

/** How long a probe with an alert can go unread before the user is told. */
const val UNREAD_AFTER_MILLIS = 5 * 60_000L

/** Notices when alerts can't go off because their probes aren't being read. */
class ReadingWatchdog {
    private val lastRead = mutableMapOf<Int, Long>()

    /** Call with the probes that have just reported a temperature. */
    fun read(channels: Collection<Int>, nowMillis: Long) {
        channels.forEach { lastRead[it] = nowMillis }
    }

    /**
     * The channels among [waiting] that have gone unread too long. A channel that has
     * never been read counts from the first time it is asked about.
     */
    fun unread(waiting: Collection<Int>, nowMillis: Long): List<Int> {
        lastRead.keys.retainAll(waiting.toSet())
        return waiting.filter { nowMillis - lastRead.getOrPut(it) { nowMillis } >= UNREAD_AFTER_MILLIS }
    }
}
