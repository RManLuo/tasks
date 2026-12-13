package org.tasks.sync

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import org.mockito.kotlin.mock
import org.mockito.kotlin.doReturn
import org.tasks.billing.SubscriptionProvider
import org.tasks.data.dao.CaldavDao

@OptIn(ExperimentalCoroutinesApi::class)
class SyncRunnerStatusTest {
    @Test
    fun reportsRunningUntilThePassEndsThenItsFinishTime() = runTest {
        val dao = mock<CaldavDao> { onBlocking { getAccounts() } doReturn emptyList() }
        val subscriptions = mock<SubscriptionProvider>()
        val release = CompletableDeferred<Unit>()
        val runner = SyncRunner(this, dao, { subscriptions }, subscriptionFreeClient = true,
            pass = { release.await() }, now = { 1234L })

        assertEquals(SyncRunner.Status(), runner.status.value)
        runner.sync(SyncSource.USER_INITIATED)
        runCurrent()
        assertEquals(SyncRunner.Status(running = true), runner.status.value)
        release.complete(Unit)
        runCurrent()
        assertEquals(SyncRunner.Status(running = false, lastFinishedAt = 1234L), runner.status.value)
    }

    @Test
    fun aFailedPassStillEndsTheRunningState() = runTest {
        val dao = mock<CaldavDao> { onBlocking { getAccounts() } doReturn emptyList() }
        val runner = SyncRunner(this, dao, { mock<SubscriptionProvider>() }, subscriptionFreeClient = true,
            pass = { error("offline") }, now = { 99L })
        runCatching { runner.syncNow(SyncSource.BACKGROUND) }
        assertEquals(SyncRunner.Status(running = false, lastFinishedAt = 99L), runner.status.value)
    }
}
