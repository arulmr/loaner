package com.arulm.loaner

data class SyncState(val data: AppData = AppData(), val revision: Long = 0, val dirty: Boolean = false)

enum class SyncDecision { APPLY_REMOTE, UPLOAD_LOCAL, CONFLICT, UNCHANGED }

object SyncPolicy {
    fun decide(local: SyncState, remoteRevision: Long): SyncDecision = when {
        local.dirty && local.revision != remoteRevision -> SyncDecision.CONFLICT
        local.dirty -> SyncDecision.UPLOAD_LOCAL
        local.revision != remoteRevision -> SyncDecision.APPLY_REMOTE
        else -> SyncDecision.UNCHANGED
    }
}
