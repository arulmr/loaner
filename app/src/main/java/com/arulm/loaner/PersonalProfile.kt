package com.arulm.loaner

import android.content.Context
import android.util.AtomicFile
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.MetadataChanges
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.time.LocalDateTime

/** Personal loans have an independent, encrypted local store and Firestore revision stream. */
class PersonalProfile(private val context: Context, private val onDataChanged: (PersonalData) -> Unit) {
    private val prefs = context.getSharedPreferences("profile-sync", Context.MODE_PRIVATE)
    private val app = FirebaseApp.getApps(context).firstOrNull() ?: FirebaseApp.initializeApp(context)
    private val auth = app?.let { FirebaseAuth.getInstance(it) }
    private val db = app?.let { FirebaseFirestore.getInstance(it) }
    val configured get() = app != null
    var syncEnabled by mutableStateOf(prefs.getBoolean("personalSync", false)); private set
    var unlocked by mutableStateOf(false); private set
    var data by mutableStateOf(PersonalData()); private set
    var status by mutableStateOf("Unlock Personal Loans to view data"); private set
    var lastSyncedAt by mutableStateOf<LocalDateTime?>(null); private set
    var conflict by mutableStateOf(false); private set
    var ready by mutableStateOf(false); private set
    var busy by mutableStateOf(false); private set
    private var key: String? = null
    private var uid: String? = null
    private var state = PersonalSyncState()
    private var remote: PersonalSyncState? = null
    private var registration: ListenerRegistration? = null
    private var session = 0L
    private val authListener = FirebaseAuth.AuthStateListener { switchAccount(it.currentUser?.uid) }

    init {
        auth?.addAuthStateListener(authListener)
    }

    fun unlock(passphrase: String): Boolean {
        if (passphrase.length < 8) { status = "Key must have at least 8 characters"; return false }
        return try {
            // Verify any existing on-device copy before showing account or local data.
            val local = localFile().takeIf(File::exists)?.let { personalDataFromJson(PersonalVault.decrypt(it.readText(), passphrase)) }
            val account = uid?.takeIf { syncEnabled }?.let { accountFile(it).takeIf(File::exists)?.let { file -> readState(file, passphrase) } }
            key = passphrase
            unlocked = true
            data = account?.data ?: if (uid != null && syncEnabled) PersonalData() else local ?: PersonalData()
            state = account ?: PersonalSyncState(data)
            status = if (uid != null && syncEnabled) "Connecting personal-loan sync…" else "Personal loans on this device"
            if (uid != null && syncEnabled) listen()
            true
        } catch (_: Exception) { status = "Incorrect key or unreadable personal-loan data"; false }
    }

    fun lock() {
        registration?.remove(); registration = null; session++
        key = null; unlocked = false; data = PersonalData(); state = PersonalSyncState()
        remote = null; conflict = false; ready = false; busy = false; lastSyncedAt = null
        status = "Unlock Personal Loans to view data"
        onDataChanged(data)
    }

    fun updateSyncEnabled(value: Boolean) {
        if (syncEnabled == value) return
        registration?.remove(); registration = null; session++
        syncEnabled = value
        prefs.edit().putBoolean("personalSync", value).apply()
        remote = null; conflict = false; ready = false; busy = false; lastSyncedAt = null
        if (unlocked) switchAccount(uid) else status = "Unlock Personal Loans to view data"
    }

    private fun switchAccount(newUid: String?) {
        registration?.remove(); registration = null; session++
        uid = newUid; remote = null; conflict = false; ready = false; busy = false; lastSyncedAt = null
        val passphrase = key ?: return
        try {
            if (newUid != null && syncEnabled) {
                state = accountFile(newUid).takeIf(File::exists)?.let { readState(it, passphrase) } ?: PersonalSyncState()
                data = state.data
                status = if (state.dirty) "Personal changes waiting for connection" else "Connecting personal-loan sync…"
                listen()
            } else {
                data = localFile().takeIf(File::exists)?.let { personalDataFromJson(PersonalVault.decrypt(it.readText(), passphrase)) } ?: PersonalData()
                state = PersonalSyncState(data)
                status = "Personal loans on this device"
            }
            onDataChanged(data)
        } catch (_: Exception) { lock(); status = "Unlock with the key for this personal-loan profile" }
    }

    fun save(newData: PersonalData) {
        val passphrase = key ?: error("Unlock Personal Loans first")
        val account = uid?.takeIf { syncEnabled }
        if (account == null) {
            atomicWrite(localFile(), PersonalVault.encrypt(newData.toJson().toString(), passphrase))
            data = newData
            status = "Saved on this device"
        } else {
            val next = state.copy(data = newData, dirty = true)
            persist(account, next, passphrase)
            state = next; data = newData
            status = "Personal changes pending sync"
            if (ready && !conflict) upload()
        }
        onDataChanged(data)
    }

    fun exportEncrypted(): String {
        val passphrase = key ?: error("Unlock Personal Loans first")
        return PersonalVault.encrypt(data.toJson().toString(), passphrase)
    }

    fun importEncrypted(blob: String) {
        val passphrase = key ?: error("Unlock Personal Loans first")
        save(personalDataFromJson(PersonalVault.decrypt(blob, passphrase)))
    }

    fun importLocalIntoAccount() {
        val passphrase = key ?: return
        check(uid != null && syncEnabled && ready && !conflict) { "Personal sync is not ready" }
        val original = localFile().takeIf(File::exists)?.let { personalDataFromJson(PersonalVault.decrypt(it.readText(), passphrase)) }
            ?: error("No original local personal loans are available")
        save(original)
    }

    fun hasOriginalLocalCopy(): Boolean = localFile().exists()

    fun retry() {
        if (key == null || uid == null || !syncEnabled) return
        registration?.remove(); registration = null
        status = "Connecting personal-loan sync…"
        listen()
    }

    fun keepCloud() {
        val cloud = remote ?: return
        val account = uid ?: return
        val passphrase = key ?: return
        atomicWrite(recoveryFile(account), PersonalVault.encrypt(state.data.toJson().toString(), passphrase))
        acceptRemote(cloud)
    }

    fun keepDevice() {
        val cloud = remote ?: return
        val account = uid ?: return
        val passphrase = key ?: return
        atomicWrite(recoveryFile(account), PersonalVault.encrypt(cloud.data.toJson().toString(), passphrase))
        val next = state.copy(revision = cloud.revision, dirty = true)
        persist(account, next, passphrase); state = next
        conflict = false; upload()
    }

    fun recoveryEncrypted(): String? = uid?.let { recoveryFile(it).takeIf(File::exists)?.readText() }

    private fun listen() {
        val account = uid ?: return
        if (!syncEnabled || key == null) return
        val started = ++session
        registration = document(account).addSnapshotListener(MetadataChanges.INCLUDE) { snapshot, failure ->
            if (uid != account || session != started || !syncEnabled || key == null) return@addSnapshotListener
            if (failure != null) {
                ready = false
                status = if ((failure as? FirebaseFirestoreException)?.code == FirebaseFirestoreException.Code.PERMISSION_DENIED)
                    "Personal sync denied by Firestore rules. Allow your UID for personalWorkspace."
                else "Personal sync unavailable: ${failure.localizedMessage}"
                return@addSnapshotListener
            }
            if (snapshot == null) return@addSnapshotListener
            if (snapshot.metadata.isFromCache) {
                ready = false
                status = if (state.dirty) "Offline · personal changes pending" else "Offline · showing saved personal loans"
                return@addSnapshotListener
            }
            if (snapshot.metadata.hasPendingWrites() || busy) return@addSnapshotListener
            try {
                val cloud = if (snapshot.exists()) PersonalSyncState(
                    personalDataFromJson(PersonalVault.decrypt(snapshot.getString("payload") ?: error("Missing payload"), key!!)),
                    snapshot.getLong("revision") ?: error("Missing revision"),
                ) else PersonalSyncState()
                remote = cloud; ready = true
                when (SyncPolicy.decide(SyncState(revision = state.revision, dirty = state.dirty), cloud.revision)) {
                    SyncDecision.CONFLICT -> { conflict = true; status = "Personal-loan sync conflict" }
                    SyncDecision.UPLOAD_LOCAL -> upload()
                    SyncDecision.APPLY_REMOTE -> acceptRemote(cloud)
                    SyncDecision.UNCHANGED -> { conflict = false; status = "Personal loans up to date"; lastSyncedAt = LocalDateTime.now() }
                }
            } catch (_: Exception) { ready = false; status = "Could not decrypt personal loans. Check the key." }
        }
    }

    private fun acceptRemote(cloud: PersonalSyncState) {
        val account = uid ?: return
        val passphrase = key ?: return
        persist(account, cloud, passphrase)
        state = cloud; data = cloud.data; conflict = false
        status = "Personal loans up to date"; lastSyncedAt = LocalDateTime.now()
        onDataChanged(data)
    }

    private fun upload() {
        val account = uid ?: return
        val passphrase = key ?: return
        if (busy || conflict || !ready || !state.dirty) return
        val sent = state
        val payload = PersonalVault.encrypt(sent.data.toJson().toString(), passphrase)
        if (payload.toByteArray(Charsets.UTF_8).size > 800_000) { status = "Personal sync limit reached (800 KB)"; return }
        busy = true; status = "Syncing personal loans…"
        val started = session
        val ref = document(account)
        db!!.runTransaction { transaction ->
            val snapshot = transaction.get(ref)
            val revision = if (snapshot.exists()) snapshot.getLong("revision") ?: error("Missing revision") else 0L
            check(revision == sent.revision) { "SYNC_CONFLICT" }
            transaction.set(ref, mapOf("payload" to payload, "revision" to revision + 1, "updatedAt" to FieldValue.serverTimestamp()))
            revision + 1
        }.addOnSuccessListener { revision ->
            if (uid != account || session != started) return@addOnSuccessListener
            busy = false
            try {
                val next = state.copy(revision = revision, dirty = state.data != sent.data)
                persist(account, next, passphrase); state = next
                retry()
            } catch (failure: Exception) { ready = false; status = "Personal sync cache error: ${failure.localizedMessage}" }
        }.addOnFailureListener { failure ->
            if (uid != account || session != started) return@addOnFailureListener
            busy = false
            if (generateSequence(failure as Throwable?) { it.cause }.any { it.message?.contains("SYNC_CONFLICT") == true }) {
                conflict = true; status = "Personal-loan sync conflict"; retry()
            } else status = "Personal changes saved locally · sync failed: ${failure.localizedMessage}"
        }
    }

    private fun document(account: String) = db!!.collection("users").document(account).collection("loaner").document("personalWorkspace")
    private fun localFile() = File(context.filesDir, "personal-local.enc")
    private fun accountFile(account: String) = File(context.filesDir, "personal-account-${safeId(account)}.enc")
    private fun recoveryFile(account: String) = File(context.filesDir, "personal-recovery-${safeId(account)}.enc")
    private fun safeId(value: String) = MessageDigest.getInstance("SHA-256").digest(value.toByteArray()).joinToString("") { "%02x".format(it) }
    private fun readState(file: File, passphrase: String): PersonalSyncState {
        val root = JSONObject(PersonalVault.decrypt(file.readText(), passphrase))
        return PersonalSyncState(personalDataFromJson(root.getJSONObject("data").toString()), root.getLong("revision"), root.getBoolean("dirty"))
    }
    private fun persist(account: String, value: PersonalSyncState, passphrase: String) {
        val root = JSONObject().put("data", value.data.toJson()).put("revision", value.revision).put("dirty", value.dirty)
        atomicWrite(accountFile(account), PersonalVault.encrypt(root.toString(), passphrase))
    }
    private fun atomicWrite(file: File, content: String) {
        val atomic = AtomicFile(file)
        val stream = atomic.startWrite()
        try { stream.write(content.toByteArray(Charsets.UTF_8)); atomic.finishWrite(stream) }
        catch (failure: Exception) { atomic.failWrite(stream); throw failure }
    }
    fun close() { registration?.remove(); auth?.removeAuthStateListener(authListener); key = null }
}

private data class PersonalSyncState(val data: PersonalData = PersonalData(), val revision: Long = 0, val dirty: Boolean = false)
