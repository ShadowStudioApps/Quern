package com.quern.app.data.companion

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withTimeoutOrNull

/** Browser requests that need a yes on the TV. */
enum class CompanionAction {
    BACKUP_DOWNLOAD, BACKUP_MERGE, BACKUP_REPLACE, ADDON_INSTALL, ADDON_REMOVE,
    JSON_IMPORT, SYNC_IMPORT, SYNC_EXPORT, SERVER_REMOVE
}

/** [target] is a name or a host, never a full URL. */
data class CompanionApprovalRequest(val id: Long, val action: CompanionAction, val target: String, val ip: String)

internal sealed interface Approval<out T> {
    data class Done<T>(val value: T) : Approval<T>
    data object Denied : Approval<Nothing>
    data object Busy : Approval<Nothing>
}

/** Holds at most one request while the TV asks about it. */
internal class CompanionApprovals(private val timeoutMs: Long = 60_000L) {
    private val lock = Any()
    private var waiting: CompletableDeferred<Boolean>? = null
    private var lastId = 0L
    private val _pending = MutableStateFlow<CompanionApprovalRequest?>(null)
    val pending: StateFlow<CompanionApprovalRequest?> = _pending.asStateFlow()

    /** Runs [block] only after approval, and only if [stillAllowed] holds at that moment. */
    suspend fun <T> run(
        action: CompanionAction,
        target: String,
        ip: String,
        stillAllowed: () -> Boolean,
        block: suspend () -> T
    ): Approval<T> {
        val answer = CompletableDeferred<Boolean>()
        synchronized(lock) {
            if (waiting != null) return Approval.Busy
            waiting = answer
            _pending.value = CompanionApprovalRequest(++lastId, action, target, ip)
        }
        val approved = try {
            // Checked after registering, so a revocation cannot slip in between.
            stillAllowed() && withTimeoutOrNull(timeoutMs) { answer.await() } == true
        } finally {
            synchronized(lock) {
                if (waiting === answer) {
                    waiting = null
                    _pending.value = null
                }
            }
        }
        return if (approved && stillAllowed()) Approval.Done(block()) else Approval.Denied
    }

    /** By id, so a late key press cannot approve a newer request. */
    fun answer(id: Long, approved: Boolean) = synchronized(lock) {
        if (_pending.value?.id == id) waiting?.complete(approved)
        Unit
    }

    fun cancel() = synchronized(lock) {
        waiting?.complete(false)
        Unit
    }
}
