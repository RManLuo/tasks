package org.tasks.sync

import co.touchlab.kermit.Logger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.tasks.billing.SubscriptionProvider
import org.tasks.data.dao.CaldavDao
import org.tasks.data.entity.CaldavAccount

private const val TAG = "SyncRunner"

class SyncRunner(
    private val scope: CoroutineScope,
    private val caldavDao: CaldavDao,
    private val subscriptionProvider: () -> SubscriptionProvider,
    private val subscriptionFreeClient: Boolean = false,
    private val now: () -> Long = { org.tasks.time.DateTimeUtils2.currentTimeMillis() },
    private val pass: suspend (SyncPass) -> Unit,
) {
    /** [lastFinishedAt] is the wall-clock time the most recent pass ended, or null before the first. */
    data class Status(val running: Boolean = false, val lastFinishedAt: Long? = null)

    class SyncPass(
        val accounts: List<CaldavAccount>,
        val hasPro: Boolean,
        val googleAndMicrosoftPro: Boolean,
    ) {
        fun accounts(vararg types: Int): List<CaldavAccount> = accounts.filter { it.accountType in types }
    }

    private val mutex = Mutex()
    private val pending = MutableStateFlow(false)
    private val _status = MutableStateFlow(Status())
    val status: StateFlow<Status> = _status.asStateFlow()

    fun sync(source: SyncSource) {
        scope.launch {
            if (!mutex.tryLock()) {
                pending.value = true
                return@launch
            }
            try {
                do {
                    pending.value = false
                    track { runPass(source) }
                } while (pending.getAndUpdate { false })
            } finally {
                mutex.unlock()
            }
        }
    }

    suspend fun syncNow(source: SyncSource) = mutex.withLock { track { runPass(source) } }

    private suspend fun track(block: suspend () -> Unit) {
        _status.value = _status.value.copy(running = true)
        try {
            block()
        } finally {
            _status.value = Status(running = false, lastFinishedAt = now())
        }
    }

    private suspend fun runPass(source: SyncSource) {
        val subscriptionProvider = subscriptionProvider()
        val accounts = caldavDao.getAccounts()
        val hasTasksOrg = accounts.any { it.isTasksOrg }
        if (!subscriptionFreeClient && !hasTasksOrg && !subscriptionProvider.awaitVerification()) {
            Logger.e(TAG) { "Could not confirm subscription, syncing without pro" }
        }
        val hasPro = subscriptionFreeClient || hasTasksOrg || subscriptionProvider.subscription.first() != null
        Logger.d(TAG) { "sync source=$source accounts=${accounts.size} pro=$hasPro" }
        pass(
            SyncPass(
                accounts = accounts,
                hasPro = hasPro,
                googleAndMicrosoftPro = hasPro || !subscriptionProvider.googleAndMicrosoftRequirePro,
            )
        )
    }
}
