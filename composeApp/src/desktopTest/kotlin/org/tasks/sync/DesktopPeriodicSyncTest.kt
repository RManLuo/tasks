package org.tasks.sync

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.time.Duration.Companion.minutes

@OptIn(ExperimentalCoroutinesApi::class)
class DesktopPeriodicSyncTest {
    @Test
    fun requestsASyncEveryFifteenMinutes() = runTest {
        var requests = 0
        val job = launch { DesktopPeriodicSync({ requests++ }, { testScheduler.currentTime }).run() }
        advanceTimeBy(14.minutes)
        runCurrent()
        assertEquals(0, requests)
        advanceTimeBy(1.minutes)
        runCurrent()
        assertEquals(1, requests)
        advanceTimeBy(30.minutes)
        runCurrent()
        assertEquals(3, requests)
        job.cancel()
    }

    @Test
    fun catchesUpOnTheFirstTickAfterTheClockJumpsForward() = runTest {
        var requests = 0
        var skipped = 0L
        val job = launch {
            DesktopPeriodicSync({ requests++ }, { testScheduler.currentTime + skipped }).run()
        }
        advanceTimeBy(2.minutes)
        runCurrent()
        skipped = 60.minutes.inWholeMilliseconds // the machine slept for an hour
        advanceTimeBy(1.minutes)
        runCurrent()
        assertEquals(1, requests)
        advanceTimeBy(10.minutes)
        runCurrent()
        assertEquals(1, requests)
        job.cancel()
    }
}
