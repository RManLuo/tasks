package org.tasks.sync

import kotlinx.coroutines.delay
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes

/**
 * Requests a background sync whenever [interval] of wall-clock time has passed since the previous
 * request, including while the window is hidden in the tray. Checking the wall clock on a short
 * [tick] rather than sleeping for the whole interval lets a machine that wakes from sleep catch up
 * within one tick instead of waiting out a delay that did not advance while it was suspended.
 */
class DesktopPeriodicSync(
    private val request: () -> Unit,
    private val now: () -> Long,
    private val interval: Duration = DEFAULT_INTERVAL,
    private val tick: Duration = 1.minutes,
) {
    suspend fun run(): Nothing {
        var last = now()
        while (true) {
            delay(tick)
            val current = now()
            // A clock moved backwards would otherwise postpone the next sync by the same amount.
            if (current - last >= interval.inWholeMilliseconds || current < last) {
                last = current
                request()
            }
        }
    }

    companion object {
        val DEFAULT_INTERVAL = 15.minutes
    }
}
