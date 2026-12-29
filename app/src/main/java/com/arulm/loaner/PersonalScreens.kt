@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.arulm.loaner

import android.app.DatePickerDialog
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import java.text.NumberFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val personalCurrency = NumberFormat.getCurrencyInstance(Locale("en", "IN"))
private val personalDate = DateTimeFormatter.ofPattern("dd MMM yyyy")
private fun rupees(value: Double) = personalCurrency.format(value)
private fun day(value: LocalDate) = value.format(personalDate)

@Composable
fun PersonalGate(vm: LoanViewModel) {
    var passphrase by remember { mutableStateOf("") }
    var keyVisible by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(Icons.Default.Lock, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(42.dp))
        Spacer(Modifier.height(16.dp))
        Text("Unlock Personal Loans", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text("Use the same personal-loan key on every device. A new profile requires at least 8 characters.", style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(16.dp))
        OutlinedTextField(passphrase, { passphrase = it }, label = { Text("Personal-loan key") },
            visualTransformation = if (keyVisible) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = { IconButton(onClick = { keyVisible = !keyVisible }) {
                Icon(if (keyVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                    contentDescription = if (keyVisible) "Hide key" else "Show key")
            } },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { if (vm.personal.unlock(passphrase)) passphrase = "" }),
            singleLine = true, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(8.dp))
        Text(vm.personal.status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(16.dp))
        Button(onClick = { if (vm.personal.unlock(passphrase)) passphrase = "" }, modifier = Modifier.fillMaxWidth()) { Text("Unlock") }
    }
}

@Composable
fun PersonalDashboardScreen(vm: LoanViewModel) {
    var asOf by remember { mutableStateOf(LocalDate.now()) }
    val today = LocalDate.now()
    val active = vm.personal.data.loans.filter { it.active && !it.closed }
    val inactive = vm.personal.data.loans.filter { !it.active && !it.closed }
    val closed = vm.personal.data.loans.filter { it.closed }
    var showInactive by remember { mutableStateOf(false) }
    var showClosed by remember { mutableStateOf(false) }
    val figures = active.map { PersonalCalculator.figures(it, asOf) }
    val principal = active.sumOf { it.amount }
    val interest = figures.sumOf { it.totalInterest }
    val paidPrincipal = figures.sumOf { it.principalPaid }
    val paidInterest = figures.sumOf { it.interestPaid }
    val repaying = figures.sumOf { it.repaying }
    val received = figures.sumOf { it.received }
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Text("Personal loans", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            PersonalDateField("Outstanding as of", asOf) { asOf = it }
        }
        item {
            Card(Modifier.fillMaxWidth().clickable { vm.screen = Screen.Settings }) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.CloudSync, null)
                    Spacer(Modifier.width(12.dp))
                    Column { Text("Personal-loan sync", fontWeight = FontWeight.Bold); Text(vm.personal.status, style = MaterialTheme.typography.bodySmall) }
                }
            }
        }
        item { PersonalStatsCard("Portfolio", listOf(
            "Active loans" to active.size.toString(), "Total principal" to rupees(principal),
            "Principal left" to rupees(figures.sumOf { it.outstandingPrincipal }),
            "Total interest" to rupees(interest), "Interest left" to rupees(figures.sumOf { it.remainingInterest }),
            "Upcoming EMI total" to rupees(active.sumOf { PersonalCalculator.upcomingEmi(it, today)?.payment ?: 0.0 }),
        )) }
        item { PersonalStatsCard("Repayment picture", listOf(
            "Received" to rupees(received), "Repaying" to rupees(repaying), "Extra" to rupees(repaying - received),
            "Principal paid" to String.format(Locale.US, "%.1f%%", if (principal == 0.0) 0.0 else paidPrincipal / principal * 100.0),
            "Interest paid" to String.format(Locale.US, "%.1f%%", if (interest == 0.0) 0.0 else paidInterest / interest * 100.0),
        )) }
        item { Text("Active loans (${active.size})", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold) }
        if (active.isEmpty()) item { Text("No active personal loans yet.") }
        items(active.sortedBy { PersonalCalculator.upcomingEmi(it, today)?.date ?: LocalDate.MAX }, key = { it.id }) { loan ->
            PersonalLoanCard(loan, asOf, today) { vm.screen = Screen.PersonalDetails(loan.id) }
        }
        item { TextButton(onClick = { showInactive = !showInactive }) { Text("${if (showInactive) "Hide" else "Show"} inactive loans (${inactive.size})") } }
        if (showInactive) items(inactive, key = { "inactive-${it.id}" }) { loan ->
            PersonalLoanCard(loan, asOf, today) { vm.screen = Screen.PersonalDetails(loan.id) }
        }
        item { TextButton(onClick = { showClosed = !showClosed }) { Text("${if (showClosed) "Hide" else "Show"} closed loans (${closed.size})") } }
        if (showClosed) items(closed, key = { "closed-${it.id}" }) { loan ->
            PersonalLoanCard(loan, asOf, today) { vm.screen = Screen.PersonalDetails(loan.id) }
        }
        item { TextButton(onClick = { vm.screen = Screen.PersonalLoans }) { Text("View and sort all personal loans") } }
    }
}

@Composable private fun PersonalStatsCard(title: String, values: List<Pair<String, String>>) {
    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp)) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            values.forEach { (label, value) ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(label, style = MaterialTheme.typography.bodyMedium)
                    Text(value, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
fun PersonalLoansScreen(vm: LoanViewModel, onExportXlsx: (List<PersonalLoan>, Set<String>, LocalDate) -> Unit) {
    var category by remember { mutableStateOf("Active") }
    var sort by remember { mutableStateOf("Name") }
    var asOf by remember { mutableStateOf(LocalDate.now()) }
    val today = LocalDate.now()
    var exportDialog by remember { mutableStateOf(false) }
    val active = vm.personal.data.loans.filter { it.active && !it.closed }
    val selected = remember(vm.personal.data.loans) { mutableStateListOf<String>().apply { addAll(active.map { it.id }) } }
    val source = when (category) {
        "Inactive" -> vm.personal.data.loans.filter { !it.active && !it.closed }
        "Closed" -> vm.personal.data.loans.filter { it.closed }
        else -> active
    }
    val loans = when (sort) {
        "Interest" -> source.sortedByDescending { PersonalCalculator.figures(it, asOf).totalInterest }
        "Principal" -> source.sortedByDescending { it.amount }
        "EMI" -> source.sortedByDescending { PersonalCalculator.upcomingEmi(it, today)?.payment ?: 0.0 }
        else -> source.sortedBy { it.name.lowercase() }
    }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(contentPadding = PaddingValues(16.dp, 12.dp, 16.dp, 100.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("Active", "Inactive", "Closed").forEach { label -> FilterChip(category == label, { category = label }, { Text(label) }) }
                }
                PersonalDateField("As of", asOf) { asOf = it }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("Name", "Interest", "Principal", "EMI").forEach { label ->
                        FilterChip(sort == label, { sort = label }, { Text(label) })
                    }
                }
                if (category == "Active") OutlinedButton(onClick = { exportDialog = true }, enabled = selected.isNotEmpty()) {
                    Icon(Icons.Default.FileDownload, null); Spacer(Modifier.width(6.dp)); Text("Export selected XLSX")
                }
            }
            if (loans.isEmpty()) item { Text("No ${category.lowercase()} personal loans.") }
            items(loans, key = { it.id }) { loan ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (category == "Active") Checkbox(loan.id in selected, { if (it) selected.add(loan.id) else selected.remove(loan.id) })
                    Box(Modifier.weight(1f)) { PersonalLoanCard(loan, asOf, today) { vm.screen = Screen.PersonalDetails(loan.id) } }
                }
            }
        }
        FloatingActionButton(onClick = { vm.screen = Screen.PersonalEdit() }, modifier = Modifier.align(Alignment.BottomEnd).padding(18.dp)) {
            Icon(Icons.Default.Add, "Add personal loan")
        }
    }
    if (exportDialog) {
        val checked = remember { mutableStateListOf<String>().apply { addAll(PersonalXlsx.columns.keys) } }
        AlertDialog(onDismissRequest = { exportDialog = false }, title = { Text("Export active loans") },
            text = { Column { Text("The XLSX spreadsheet is not encrypted. Store it privately."); PersonalXlsx.columns.forEach { (key, label) -> Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(key in checked, { if (it) checked.add(key) else checked.remove(key) }); Text(label)
            } } } },
            confirmButton = { TextButton(onClick = {
                onExportXlsx(active.filter { it.id in selected }, checked.toSet(), asOf); exportDialog = false
            }, enabled = checked.isNotEmpty()) { Text("Export XLSX") } },
            dismissButton = { TextButton(onClick = { exportDialog = false }) { Text("Cancel") } })
    }
}

@Composable private fun PersonalLoanCard(loan: PersonalLoan, asOf: LocalDate, today: LocalDate, onClick: () -> Unit) {
    val f = PersonalCalculator.figures(loan, asOf)
    val upcoming = PersonalCalculator.upcomingEmi(loan, today)
    Card(Modifier.fillMaxWidth().clickable(onClick = onClick), shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(loan.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(loan.lender, style = MaterialTheme.typography.bodySmall)
            HorizontalDivider()
            Text("Received ${rupees(f.received)}  ·  Repaying ${rupees(f.repaying)}")
            Text("Extra ${rupees(f.extra)}  ·  Upcoming EMI ${rupees(upcoming?.payment ?: 0.0)}")
            Text("Principal left ${rupees(f.outstandingPrincipal)}  ·  Interest left ${rupees(f.remainingInterest)}")
            Text(if (loan.closed) "Closed ${loan.foreclosureDate?.let(::day) ?: ""}" else "${f.installmentsPaid}/${loan.tenureMonths} EMIs · Next ${upcoming?.let { "#${it.number} · ${day(it.date)}" } ?: "Complete"}",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun PersonalEditScreen(vm: LoanViewModel, id: String?, foreclose: Boolean) {
    val old = vm.personal.data.loans.firstOrNull { it.id == id }
    var name by remember(id) { mutableStateOf(old?.name ?: "") }
    var lender by remember(id) { mutableStateOf(old?.lender ?: "") }
    var amount by remember(id) { mutableStateOf(old?.amount?.toString() ?: "") }
    var fee by remember(id) { mutableStateOf(old?.processingFee?.toString() ?: "0") }
    var insurance by remember(id) { mutableStateOf(old?.insuranceAmount?.toString() ?: "0") }
    var separately by remember(id) { mutableStateOf(old?.insurancePaidSeparately ?: false) }
    var rate by remember(id) { mutableStateOf(old?.annualRate?.toString() ?: "") }
    var gst by remember(id) { mutableStateOf(old?.gstOnInterest ?: false) }
    var tenure by remember(id) { mutableStateOf(old?.tenureMonths?.toString() ?: "") }
    var years by remember(id) { mutableStateOf(false) }
    var firstDate by remember(id) { mutableStateOf(old?.firstEmiDate ?: LocalDate.now()) }
    var active by remember(id) { mutableStateOf(old?.active ?: true) }
    var closed by remember(id, foreclose) { mutableStateOf((old?.closed ?: false) || foreclose) }
    var foreclosureAmount by remember(id) { mutableStateOf(old?.foreclosureAmount?.toString() ?: "") }
    var foreclosureDate by remember(id) { mutableStateOf(old?.foreclosureDate ?: LocalDate.now()) }
    var error by remember { mutableStateOf<String?>(null) }
    LazyColumn(Modifier.fillMaxSize().imePadding(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { Text("Loan identity", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
        item { PersonalText("Loan name", name) { name = it } }
        item {
            Column {
                PersonalText("Bank or NBFC", lender) { lender = it }
                personalLenderSuggestions(vm.personal.data.loans, lender).forEach { suggestion ->
                    TextButton(onClick = { lender = suggestion }) { Text(suggestion) }
                }
            }
        }
        item { Text("Amounts and fees", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
        item { PersonalNumber("Loan amount (₹)", amount) { amount = it } }
        item { PersonalNumber("Processing fee (₹)", fee) { fee = it } }
        item { PersonalNumber("Insurance amount (₹)", insurance) { insurance = it } }
        item { PersonalCheck("Insurance paid separately", separately) { separately = it } }
        item { Text("Repayment terms", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
        item { PersonalNumber("Annual interest rate (%)", rate) { rate = it } }
        item { PersonalCheck("GST on interest", gst) { gst = it } }
        item { Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { PersonalNumber(if (years) "Tenure (years)" else "Tenure (months)", tenure) { tenure = it } }
            TextButton(onClick = { years = !years; tenure = "" }) { Text(if (years) "Years" else "Months") }
        } }
        item { PersonalDateField("First EMI date", firstDate) { firstDate = it } }
        item { PersonalCheck("Active (include in dashboard)", active) { active = it } }
        item { PersonalCheck("Closed / foreclosed", closed) { closed = it } }
        if (closed) {
            item { PersonalNumber("Foreclosure amount (₹)", foreclosureAmount) { foreclosureAmount = it } }
            item { PersonalDateField("Foreclosure date", foreclosureDate) { foreclosureDate = it } }
        }
        item {
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Button(onClick = {
                val parsedAmount = amount.toDoubleOrNull(); val parsedFee = fee.toDoubleOrNull()
                val parsedInsurance = insurance.toDoubleOrNull(); val parsedRate = rate.toDoubleOrNull()
                val parsedTenure = tenure.toIntOrNull()?.let { if (years) it * 12 else it }
                val parsedForeclosure = foreclosureAmount.toDoubleOrNull()
                error = when {
                    name.isBlank() || lender.isBlank() -> "Enter loan and lender names"
                    parsedAmount == null || !parsedAmount.isFinite() || parsedAmount <= 0 -> "Enter a valid loan amount"
                    parsedFee == null || !parsedFee.isFinite() || parsedFee < 0 || parsedInsurance == null || !parsedInsurance.isFinite() || parsedInsurance < 0 -> "Check fees and insurance"
                    parsedRate == null || !parsedRate.isFinite() || parsedRate < 0 -> "Enter a valid interest rate"
                    parsedTenure == null || parsedTenure !in 1..600 -> "Tenure must be 1–600 months"
                    closed && (parsedForeclosure == null || !parsedForeclosure.isFinite() || parsedForeclosure < 0) -> "Enter a valid foreclosure amount"
                    closed && foreclosureDate.isBefore(firstDate) -> "Check the foreclosure date"
                    else -> null
                }
                if (error == null) {
                    val saved = vm.savePersonal(PersonalLoan(old?.id ?: java.util.UUID.randomUUID().toString(), name.trim(), lender.trim(),
                        parsedAmount!!, parsedFee!!, parsedInsurance!!, separately, parsedRate!!, gst, parsedTenure!!, firstDate,
                        active, closed, if (closed) parsedForeclosure else null, if (closed) foreclosureDate else null))
                    if (saved) vm.screen = Screen.PersonalLoans
                }
            }, modifier = Modifier.fillMaxWidth()) { Text("Save personal loan") }
        }
    }
}

@Composable
fun PersonalDetailsScreen(vm: LoanViewModel, id: String) {
    val loan = vm.personal.data.loans.firstOrNull { it.id == id } ?: return
    val figures = PersonalCalculator.figures(loan)
    val upcoming = PersonalCalculator.upcomingEmi(loan)
    val schedule = remember(loan) { PersonalCalculator.schedule(loan) }
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Text(loan.name, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold); Text(loan.lender) }
        item { PersonalStatsCard("Loan", listOf(
            "Status" to if (loan.closed) "Closed" else if (loan.active) "Active" else "Inactive",
            "Loan amount" to rupees(loan.amount), "Net received" to rupees(figures.received),
            "Processing fee" to rupees(loan.processingFee), "Insurance" to rupees(loan.insuranceAmount),
            "Insurance paid separately" to if (loan.insurancePaidSeparately) "Yes" else "No",
            "Annual rate" to "${loan.annualRate}%", "GST on interest" to if (loan.gstOnInterest) "Yes" else "No",
            "First EMI" to day(loan.firstEmiDate), "Tenure" to "${loan.tenureMonths} months",
            "Last scheduled EMI" to day(figures.lastEmiDate),
        )) }
        item { PersonalStatsCard("Repayment", listOf(
            "Upcoming EMI" to rupees(upcoming?.payment ?: 0.0), "Full-term interest" to rupees(figures.totalInterest),
            "Interest paid" to rupees(figures.interestPaid), "Interest left" to rupees(figures.remainingInterest),
            "Principal paid" to rupees(figures.principalPaid), "Principal left" to rupees(figures.outstandingPrincipal),
            "Repaying" to rupees(figures.repaying), "Extra" to rupees(figures.extra),
            "EMIs paid" to "${figures.installmentsPaid}/${loan.tenureMonths}",
            "Next EMI" to (upcoming?.let { "#${it.number} · ${day(it.date)}" } ?: "None"),
        )) }
        if (loan.closed) item { PersonalStatsCard("Foreclosure", listOf(
            "Date" to (loan.foreclosureDate?.let(::day) ?: "Not entered"),
            "Amount" to rupees(loan.foreclosureAmount ?: 0.0),
        )) }
        if (!loan.closed) item { OutlinedButton(onClick = { vm.savePersonal(loan.copy(active = !loan.active)) }, modifier = Modifier.fillMaxWidth()) {
            Text(if (loan.active) "Mark inactive" else "Mark active")
        } }
        if (!loan.closed) item { OutlinedButton(onClick = { vm.screen = Screen.PersonalEdit(id, foreclose = true) }, modifier = Modifier.fillMaxWidth()) { Text("Foreclose loan") } }
        item { Button(onClick = { vm.screen = Screen.PersonalEdit(id) }, modifier = Modifier.fillMaxWidth()) { Text("Edit loan") } }
        item { Text("EMI schedule", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold) }
        items(schedule, key = { it.number }) { row ->
            Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(12.dp)) {
                Text("#${row.number} · ${day(row.date)}", fontWeight = FontWeight.Bold)
                Text("EMI ${rupees(row.payment)} · Principal ${rupees(row.principal)}")
                Text("Interest ${rupees(row.interest)}${if (row.gst > 0) " · GST ${rupees(row.gst)}" else ""}")
                Text("Balance ${rupees(row.balance)} · ${"%.1f".format(row.percentPaid)}% paid")
            } }
        }
    }
}

@Composable
fun PersonalSyncPanel(vm: LoanViewModel) {
    val profile = vm.personal
    var action by remember { mutableStateOf<String?>(null) }
    Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Personal-loan sync", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Sync personal loans on this device", modifier = Modifier.weight(1f))
            Switch(profile.syncEnabled, { profile.updateSyncEnabled(it) })
        }
        Text(profile.status)
        Text("Last sync: ${profile.lastSyncedAt?.format(DateTimeFormatter.ofPattern("dd MMM yyyy, HH:mm")) ?: "Never"}")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { profile.retry() }, enabled = profile.syncEnabled && profile.unlocked && vm.accountSync.email != null && !profile.busy) { Text("Sync now") }
            OutlinedButton(onClick = { profile.lock() }, enabled = profile.unlocked) { Text("Lock profile") }
        }
        if (profile.conflict) Button(onClick = { action = "conflict" }) { Text("Resolve personal conflict") }
        if (profile.syncEnabled && profile.unlocked && vm.accountSync.email != null) {
            TextButton(onClick = { action = "import" }, enabled = profile.ready && !profile.conflict && profile.hasOriginalLocalCopy()) { Text("Import original local personal loans") }
            TextButton(onClick = { action = "restore" }, enabled = profile.recoveryEncrypted() != null) { Text("Restore personal recovery copy") }
        }
    } }
    if (action == "conflict") AlertDialog(onDismissRequest = { action = null }, title = { Text("Resolve personal-loan conflict") },
        text = { Text("Choose a copy. The discarded copy will be saved encrypted on this device.") },
        confirmButton = { TextButton(onClick = { action = "cloud" }) { Text("Use cloud") } },
        dismissButton = { TextButton(onClick = { action = "device" }) { Text("Use device") } })
    else if (action != null) AlertDialog(onDismissRequest = { action = null }, title = { Text("Confirm personal data replacement") },
        text = { Text(when (action) {
            "import" -> "Replace the synced personal loans with this device's original local personal loans?"
            "restore" -> "Replace synced personal loans with the last encrypted recovery copy?"
            "cloud" -> "Replace this device's personal-loan edits with the cloud copy? The device copy will be saved for recovery."
            else -> "Replace cloud personal loans with this device's copy? The cloud copy will be saved for recovery."
        }) },
        confirmButton = { TextButton(onClick = {
            runCatching { when (action) {
                "cloud" -> profile.keepCloud(); "device" -> profile.keepDevice()
                "import" -> profile.importLocalIntoAccount()
                "restore" -> profile.recoveryEncrypted()?.let(profile::importEncrypted)
            } }.onFailure { vm.message = "Personal sync action failed: ${it.localizedMessage}" }
            action = null
        }) { Text("Replace") } }, dismissButton = { TextButton(onClick = { action = null }) { Text("Cancel") } })
}

@Composable private fun PersonalText(label: String, value: String, onChange: (String) -> Unit) =
    OutlinedTextField(value, onChange, label = { Text(label) }, singleLine = true, modifier = Modifier.fillMaxWidth())

@Composable private fun PersonalNumber(label: String, value: String, onChange: (String) -> Unit) =
    OutlinedTextField(value, onChange, label = { Text(label) }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())

@Composable private fun PersonalCheck(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(checked, onChange); Text(label) }
}

@Composable private fun PersonalDateField(label: String, value: LocalDate, onChange: (LocalDate) -> Unit) {
    val context = LocalContext.current
    OutlinedButton(onClick = {
        DatePickerDialog(context, { _, year, month, day -> onChange(LocalDate.of(year, month + 1, day)) },
            value.year, value.monthValue - 1, value.dayOfMonth).show()
    }, modifier = Modifier.fillMaxWidth()) {
        Icon(Icons.Default.CalendarMonth, null); Spacer(Modifier.width(8.dp)); Text("$label: ${day(value)}")
    }
}
