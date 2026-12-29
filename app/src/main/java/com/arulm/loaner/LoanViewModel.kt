package com.arulm.loaner

import android.app.Application
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import java.security.MessageDigest
import java.time.LocalDate

class LoanViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = LoanRepository(application)
    private val prefs = application.getSharedPreferences("security", Context.MODE_PRIVATE)

    var data by mutableStateOf(repository.load()); private set
    var unlocked by mutableStateOf(!hasPin()); private set
    var screen by mutableStateOf<Screen>(if (prefs.getBoolean("personalProfile", false)) Screen.PersonalDashboard else Screen.Dashboard)
    var message by mutableStateOf<String?>(null)
    var darkMode by mutableStateOf(prefs.getBoolean("darkMode", false)); private set
    var profile by mutableStateOf(if (prefs.getBoolean("personalProfile", false)) Profile.PERSONAL else Profile.GOLD); private set
    var biometricEnabled by mutableStateOf(hasPin() && prefs.getBoolean("biometricEnabled", false)); private set
    var updateDownloadProgress by mutableStateOf<Int?>(null)
    val accountSync = AccountSync(application) { accountData, accountChanged ->
        data = accountData ?: repository.load()
        if (accountChanged) screen = if (profile == Profile.PERSONAL) Screen.PersonalDashboard else Screen.Dashboard
        val details = screen as? Screen.LoanDetails
        if (details != null && data.loans.none { it.id == details.id }) screen = Screen.Loans
    }
    val personal = PersonalProfile(application) { personalData ->
        val details = screen as? Screen.PersonalDetails
        if (details != null && personalData.loans.none { it.id == details.id }) screen = Screen.PersonalLoans
    }

    fun switchProfile() {
        profile = if (profile == Profile.GOLD) Profile.PERSONAL else Profile.GOLD
        prefs.edit().putBoolean("personalProfile", profile == Profile.PERSONAL).apply()
        screen = if (profile == Profile.GOLD) Screen.Dashboard else Screen.PersonalDashboard
    }

    fun savePersonal(loan: PersonalLoan): Boolean {
        val list = personal.data.loans.toMutableList()
        val index = list.indexOfFirst { it.id == loan.id }
        if (index >= 0) list[index] = loan else list.add(loan)
        return runCatching { personal.save(PersonalData(list)) }.onFailure { message = "Could not save personal loan: ${it.localizedMessage}" }.isSuccess
    }

    fun deletePersonal(id: String) {
        runCatching { personal.save(PersonalData(personal.data.loans.filterNot { it.id == id })) }
            .onFailure { message = "Could not delete personal loan: ${it.localizedMessage}" }
    }

    fun saveLender(lender: Lender) {
        val list = data.lenders.toMutableList()
        val index = list.indexOfFirst { it.id == lender.id }
        if (index >= 0) list[index] = lender else list.add(lender)
        val loans = data.loans.map { if (it.lenderId == lender.id) it.copy(interestCalculation = lender.interestCalculation) else it }
        update(data.copy(lenders = list.sortedBy { it.name.lowercase() }, loans = loans))
    }

    fun saveLoan(loan: Loan) {
        val list = data.loans.toMutableList()
        val index = list.indexOfFirst { it.id == loan.id }
        if (index >= 0) list[index] = loan else list.add(loan)
        update(data.copy(loans = list))
    }

    fun deleteLoan(id: String) {
        update(data.copy(loans = data.loans.filterNot { it.id == id }))
    }

    fun closeLoan(id: String, amount: Double, date: LocalDate) {
        data.loans.firstOrNull { it.id == id }?.let { saveLoan(it.copy(status = LoanStatus.CLOSED, closedOn = date, totalRepaid = amount)) }
    }

    fun renewLoan(id: String, newAmount: Double, newDate: LocalDate, newRate: Double, paid: Double) {
        data.loans.firstOrNull { it.id == id }?.let { old ->
            val cycle = LoanCycle(old.loanAmount, old.loanDate, old.annualInterestRate, paid, newDate)
            saveLoan(old.copy(loanAmount = newAmount, loanDate = newDate, annualInterestRate = newRate, status = LoanStatus.ACTIVE, closedOn = null, totalRepaid = null, history = old.history + cycle))
        }
    }

    fun exportJson(targetProfile: Profile = profile): String = if (targetProfile == Profile.PERSONAL) personal.exportEncrypted() else data.toJson().toString(2)
    fun importJson(text: String, targetProfile: Profile = profile) {
        if (targetProfile == Profile.PERSONAL) personal.importEncrypted(text) else update(appDataFromJson(text))
        message = "Backup imported"
    }
    fun importLocalIntoAccount() {
        if (accountSync.email == null || !accountSync.ready) return
        update(repository.load())
    }
    fun restoreSyncRecovery() {
        val json = accountSync.recoveryJson()
        if (json == null) message = "No conflict recovery copy is available" else importJson(json)
    }

    fun hasPin(): Boolean = prefs.contains("pinHash")
    fun verifyPin(pin: String): Boolean = hash(pin) == prefs.getString("pinHash", null).also { if (hash(pin) == it) unlocked = true }
    fun setPin(pin: String?) {
        if (pin == null) {
            prefs.edit().remove("pinHash").putBoolean("biometricEnabled", false).apply()
            biometricEnabled = false
        } else prefs.edit().putString("pinHash", hash(pin)).apply()
        unlocked = true
    }
    fun lock() { if (hasPin()) unlocked = false }
    fun updateDarkMode(enabled: Boolean) { darkMode = enabled; prefs.edit().putBoolean("darkMode", enabled).apply() }
    fun updateBiometricEnabled(enabled: Boolean) {
        biometricEnabled = enabled && hasPin()
        prefs.edit().putBoolean("biometricEnabled", biometricEnabled).apply()
    }
    fun unlockWithBiometric() { if (biometricEnabled) unlocked = true }

    private fun update(newData: AppData) {
        try {
            if (accountSync.email != null && accountSync.syncEnabled) accountSync.save(newData) else repository.save(newData)
            data = newData
        } catch (failure: Exception) {
            message = "Could not save changes: ${failure.localizedMessage}"
        }
    }
    override fun onCleared() { accountSync.close(); personal.close(); super.onCleared() }
    private fun hash(value: String): String = MessageDigest.getInstance("SHA-256").digest(value.toByteArray()).joinToString("") { "%02x".format(it) }
}

enum class Profile { GOLD, PERSONAL }

sealed interface Screen {
    data object Dashboard : Screen
    data object Loans : Screen
    data object Lenders : Screen
    data object Settings : Screen
    data class LoanDetails(val id: String) : Screen
    data class EditLoan(val id: String? = null) : Screen
    data class EditLender(val id: String? = null) : Screen

    data object PersonalDashboard : Screen
    data object PersonalLoans : Screen
    data class PersonalDetails(val id: String) : Screen
    data class PersonalEdit(val id: String? = null, val foreclose: Boolean = false) : Screen
}
