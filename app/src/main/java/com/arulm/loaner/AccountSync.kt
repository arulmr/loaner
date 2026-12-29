package com.arulm.loaner

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.MetadataChanges
import org.json.JSONObject
import java.io.File

/** One atomic, revision-checked workspace per UID. No credentials or device PINs are serialized. */
class AccountSync(private val context: Context, private val onData: (AppData?, Boolean) -> Unit) {
    private val profilePrefs = context.getSharedPreferences("profile-sync", Context.MODE_PRIVATE)
    private val app = FirebaseApp.getApps(context).firstOrNull() ?: FirebaseApp.initializeApp(context)
    private val auth = app?.let { FirebaseAuth.getInstance(it) }
    private val db = app?.let { FirebaseFirestore.getInstance(it) }
    val configured: Boolean get() = app != null
    var syncEnabled by mutableStateOf(profilePrefs.getBoolean("goldSync", true)); private set
    var email by mutableStateOf<String?>(null); private set
    var status by mutableStateOf(if (configured) "Local only · sign in to sync" else "Firebase is not configured in this build"); private set
    var busy by mutableStateOf(false); private set
    var conflict by mutableStateOf(false); private set
    var ready by mutableStateOf(false); private set
    var lastSyncedAt by mutableStateOf<java.time.LocalDateTime?>(null); private set
    private var uid: String? = null
    private var state = SyncState()
    private var registration: ListenerRegistration? = null
    private var uploading = false
    private var remote: SyncState? = null
    private var session = 0L
    private var cacheReadable = true
    private val authListener = FirebaseAuth.AuthStateListener { switchAccount(it.currentUser?.uid, it.currentUser?.email) }

    init {
        if (BuildConfig.DEBUG && BuildConfig.FIREBASE_EMULATORS) {
            auth?.useEmulator("10.0.2.2", 9099)
            db?.useEmulator("10.0.2.2", 8080)
        }
        auth?.addAuthStateListener(authListener)
    }

    fun signIn(email: String, password: String) {
        val service = auth ?: return
        if (busy) return
        busy = true
        status = "Signing in…"
        val task = service.signInWithEmailAndPassword(email.trim(), password)
        task.addOnCompleteListener {
            busy = false
            if (!it.isSuccessful) status = "Account request failed: ${it.exception?.localizedMessage ?: "Try again"}"
        }
    }

    fun resetPassword(email: String) {
        val service = auth ?: return
        if (busy) return
        busy = true
        service.sendPasswordResetEmail(email.trim()).addOnCompleteListener {
            busy = false
            status = if (it.isSuccessful) "If this account exists, a password reset email has been sent" else "Reset failed: ${it.exception?.localizedMessage}"
        }
    }

    fun signOut() { auth?.signOut() }

    fun updateSyncEnabled(value: Boolean) {
        if (syncEnabled == value) return
        syncEnabled = value
        profilePrefs.edit().putBoolean("goldSync", value).apply()
        switchAccount(auth?.currentUser?.uid, auth?.currentUser?.email)
    }

    private fun switchAccount(newUid: String?, newEmail: String?) {
        session++
        registration?.remove()
        registration = null
        uid = newUid
        email = newEmail
        uploading = false
        conflict = false
        ready = false
        lastSyncedAt = null
        remote = null
        cacheReadable = true
        if (!syncEnabled) {
            state = SyncState()
            status = "Gold-loan sync off on this device"
            onData(null, true)
            return
        }
        if (newUid == null) {
            state = SyncState()
            status = "Local only · sign in to sync"
            onData(null, true)
            return
        }
        try {
            state = readState(newUid)
        } catch (_: Exception) {
            cacheReadable = false
            status = "Account cache could not be read. Sign out and restore a backup before syncing."
            onData(AppData(), true)
            return
        }
        onData(state.data, true)
        status = if (state.dirty) "Local changes waiting for connection" else "Connecting to account…"
        listen(newUid)
    }

    private fun listen(account: String) {
        val startedSession = session
        registration = document(account).addSnapshotListener(MetadataChanges.INCLUDE) { snapshot, error ->
            if (uid != account || session != startedSession) return@addSnapshotListener
            if (error != null) { ready = false; status = "Sync unavailable: ${error.localizedMessage}"; return@addSnapshotListener }
            if (snapshot == null) return@addSnapshotListener
            if (snapshot.metadata.isFromCache) {
                ready = false
                if (!conflict) status = if (state.dirty) "Waiting for connection · local changes pending" else "Waiting for connection · showing saved account data"
                return@addSnapshotListener
            }
            if (snapshot.metadata.hasPendingWrites()) return@addSnapshotListener
            if (uploading) return@addSnapshotListener
            try {
                val cloud = if (snapshot.exists()) SyncState(
                    appDataFromJson(snapshot.getString("payload") ?: error("Missing cloud data")),
                    snapshot.getLong("revision") ?: error("Missing cloud revision"),
                ) else SyncState()
                remote = cloud
                ready = true
                when (SyncPolicy.decide(state, cloud.revision)) {
                    SyncDecision.CONFLICT -> { conflict = true; status = "Changes on another device conflict with local edits" }
                    SyncDecision.UPLOAD_LOCAL -> upload()
                    SyncDecision.APPLY_REMOTE -> acceptRemote(cloud)
                    SyncDecision.UNCHANGED -> { conflict = false; status = "Up to date"; lastSyncedAt = java.time.LocalDateTime.now() }
                }
            } catch (failure: Exception) { ready = false; status = "Could not read cloud data: ${failure.localizedMessage}" }
        }
    }

    fun save(data: AppData) {
        check(syncEnabled) { "Gold-loan sync is off on this device" }
        val account = uid ?: error("Not signed in")
        check(cacheReadable) { "Account cache is unreadable; it has been preserved for recovery" }
        val next = state.copy(data = data, dirty = true)
        persist(account, next)
        state = next
        status = "Saved on this device · pending sync"
        if (ready && !conflict) upload()
    }

    fun retry() {
        if (!syncEnabled) return
        val account = uid ?: return
        if (!cacheReadable) return
        if (uploading) return
        registration?.remove()
        status = "Connecting…"
        listen(account)
    }

    fun keepCloud() {
        val cloud = remote ?: return
        val account = uid ?: return
        // Preserve the losing copy before replacing it; it can be exported from Settings.
        persistRecovery(account, state.data)
        acceptRemote(cloud)
    }

    fun keepDevice() {
        val cloud = remote ?: return
        val account = uid ?: return
        persistRecovery(account, cloud.data)
        val next = state.copy(revision = cloud.revision, dirty = true)
        persist(account, next)
        state = next
        conflict = false
        upload()
    }

    fun recoveryJson(): String? = uid?.let { recoveryFile(it).takeIf(File::exists)?.readText() }

    private fun acceptRemote(cloud: SyncState) {
        val account = uid ?: return
        persist(account, cloud)
        state = cloud
        conflict = false
        status = "Up to date"
        lastSyncedAt = java.time.LocalDateTime.now()
        onData(cloud.data, false)
    }

    private fun upload() {
        val account = uid ?: return
        if (uploading || conflict || !state.dirty) return
        val sent = state
        val startedSession = session
        val payload = sent.data.toJson().toString()
        if (payload.toByteArray(Charsets.UTF_8).size > 800_000) { status = "Sync limit reached. Export a backup; this account exceeds 800 KB."; return }
        uploading = true
        status = "Syncing…"
        val reference = document(account)
        db!!.runTransaction { transaction ->
            val snapshot = transaction.get(reference)
            val revision = if (snapshot.exists()) snapshot.getLong("revision") ?: error("Missing cloud revision") else 0L
            check(revision == sent.revision) { "SYNC_CONFLICT" }
            transaction.set(reference, mapOf("payload" to payload, "revision" to revision + 1, "updatedAt" to FieldValue.serverTimestamp()))
            revision + 1
        }.addOnSuccessListener { revision ->
            if (uid != account || session != startedSession) return@addOnSuccessListener
            uploading = false
            // Edits made during the transaction remain dirty and are sent next.
            val next = state.copy(revision = revision, dirty = state.data != sent.data)
            try {
                persist(account, next)
                state = next
                if (state.dirty) upload() else retry()
            } catch (failure: Exception) { ready = false; status = "Could not save sync state: ${failure.localizedMessage}" }
        }.addOnFailureListener { failure ->
            if (uid != account || session != startedSession) return@addOnFailureListener
            uploading = false
            if (generateSequence(failure as Throwable?) { it.cause }.any { it.message?.contains("SYNC_CONFLICT") == true }) {
                conflict = true
                status = "Changes on another device conflict with local edits"
                retry()
            } else status = "Saved on device · sync failed. Check connection and tap Retry. ${failure.localizedMessage}"
        }
    }

    private fun document(account: String) = db!!.collection("users").document(account).collection("loaner").document("workspace")
    private fun stateFile(account: String) = File(context.filesDir, "account-${safeId(account)}.json")
    private fun recoveryFile(account: String) = File(context.filesDir, "recovery-${safeId(account)}.json")
    private fun safeId(id: String): String = java.security.MessageDigest.getInstance("SHA-256").digest(id.toByteArray()).joinToString("") { "%02x".format(it) }
    private fun readState(account: String): SyncState {
        val file = stateFile(account)
        if (!file.exists()) return SyncState()
        val root = JSONObject(file.readText())
        return SyncState(appDataFromJson(root.getJSONObject("data").toString()), root.getLong("revision"), root.getBoolean("dirty"))
    }
    private fun persist(account: String, value: SyncState) {
        val root = JSONObject().put("data", value.data.toJson()).put("revision", value.revision).put("dirty", value.dirty)
        atomicWrite(stateFile(account), root.toString())
    }
    private fun persistRecovery(account: String, data: AppData) = atomicWrite(recoveryFile(account), data.toJson().toString(2))
    private fun atomicWrite(file: File, text: String) {
        val atomic = android.util.AtomicFile(file)
        val stream = atomic.startWrite()
        try { stream.write(text.toByteArray(Charsets.UTF_8)); atomic.finishWrite(stream) }
        catch (failure: Exception) { atomic.failWrite(stream); throw failure }
    }
    fun close() { registration?.remove(); auth?.removeAuthStateListener(authListener) }
}
