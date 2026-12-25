package com.arulm.loaner

import org.junit.Assert.assertEquals
import org.junit.Test

class SyncPolicyTest {
    @Test fun remoteChangesRefreshCleanDevice() {
        assertEquals(SyncDecision.APPLY_REMOTE, SyncPolicy.decide(SyncState(revision = 2), 3))
    }
    @Test fun offlineEditsUploadAgainstSameRevision() {
        assertEquals(SyncDecision.UPLOAD_LOCAL, SyncPolicy.decide(SyncState(revision = 2, dirty = true), 2))
    }
    @Test fun simultaneousChangesRequireChoice() {
        assertEquals(SyncDecision.CONFLICT, SyncPolicy.decide(SyncState(revision = 2, dirty = true), 3))
    }
    @Test fun emptyAccountCanReceiveFirstLocalImport() {
        assertEquals(SyncDecision.UPLOAD_LOCAL, SyncPolicy.decide(SyncState(dirty = true), 0))
    }
    @Test fun unchangedSnapshotDoesNotWrite() {
        assertEquals(SyncDecision.UNCHANGED, SyncPolicy.decide(SyncState(revision = 3), 3))
    }
}
