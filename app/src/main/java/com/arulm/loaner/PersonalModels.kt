package com.arulm.loaner

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.YearMonth
import java.util.UUID
import kotlin.math.min
import kotlin.math.pow

data class PersonalLoan(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val lender: String,
    val amount: Double,
    val processingFee: Double = 0.0,
    val insuranceAmount: Double = 0.0,
    val insurancePaidSeparately: Boolean = false,
    val annualRate: Double,
    val gstOnInterest: Boolean = false,
    val tenureMonths: Int,
    val firstEmiDate: LocalDate,
    val active: Boolean = true,
    val closed: Boolean = false,
    val foreclosureAmount: Double? = null,
    val foreclosureDate: LocalDate? = null,
)

data class PersonalData(val loans: List<PersonalLoan> = emptyList()) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("formatVersion", 1)
        put("profile", "personal")
        put("loans", JSONArray().apply { loans.forEach { loan -> put(loan.toJson()) } })
    }
}

fun personalDataFromJson(text: String): PersonalData {
    val root = JSONObject(text)
    require(root.getString("profile") == "personal" && root.getInt("formatVersion") == 1) { "Not a supported personal-loan backup" }
    val loans = root.getJSONArray("loans")
    return PersonalData((0 until loans.length()).map { i ->
        val o = loans.getJSONObject(i)
        PersonalLoan(
            id = o.getString("id"), name = o.getString("name"), lender = o.getString("lender"),
            amount = o.getDouble("amount"), processingFee = o.getDouble("processingFee"),
            insuranceAmount = o.getDouble("insuranceAmount"), insurancePaidSeparately = o.getBoolean("insurancePaidSeparately"),
            annualRate = o.getDouble("annualRate"), gstOnInterest = o.getBoolean("gstOnInterest"),
            tenureMonths = o.getInt("tenureMonths"), firstEmiDate = LocalDate.parse(o.getString("firstEmiDate")),
            active = o.getBoolean("active"), closed = o.getBoolean("closed"),
            foreclosureAmount = if (o.isNull("foreclosureAmount")) null else o.getDouble("foreclosureAmount"),
            foreclosureDate = o.optString("foreclosureDate").takeIf { it.isNotBlank() && it != "null" }?.let(LocalDate::parse),
        )
    }.also { list ->
        require(list.all { it.amount.isFinite() && it.amount > 0 && it.tenureMonths in 1..600 && it.annualRate.isFinite() && it.annualRate >= 0 && it.processingFee.isFinite() && it.processingFee >= 0 && it.insuranceAmount.isFinite() && it.insuranceAmount >= 0 && (it.foreclosureAmount == null || it.foreclosureAmount.isFinite() && it.foreclosureAmount >= 0) }) { "Invalid personal-loan data" }
        require(list.map { it.id }.distinct().size == list.size) { "Duplicate personal-loan ID" }
    })
}

private fun PersonalLoan.toJson(): JSONObject = JSONObject().apply {
    put("id", id); put("name", name); put("lender", lender); put("amount", amount)
    put("processingFee", processingFee); put("insuranceAmount", insuranceAmount)
    put("insurancePaidSeparately", insurancePaidSeparately); put("annualRate", annualRate)
    put("gstOnInterest", gstOnInterest); put("tenureMonths", tenureMonths)
    put("firstEmiDate", firstEmiDate.toString()); put("active", active); put("closed", closed)
    put("foreclosureAmount", foreclosureAmount ?: JSONObject.NULL)
    put("foreclosureDate", foreclosureDate?.toString() ?: JSONObject.NULL)
}

data class EmiRow(
    val number: Int, val date: LocalDate, val payment: Double, val principal: Double,
    val interest: Double, val gst: Double, val balance: Double, val percentPaid: Double,
)

data class PersonalFigures(
    val emi: Double, val received: Double, val scheduledRepayment: Double, val repaying: Double,
    val extra: Double, val totalInterest: Double, val interestPaid: Double, val principalPaid: Double,
    val outstandingPrincipal: Double, val remainingInterest: Double, val installmentsPaid: Int,
    val remainingInstallments: Int, val nextEmiDate: LocalDate?, val lastEmiDate: LocalDate,
)

/** Reducing-balance amortization. The selected date treats due EMIs as paid, as in the reference app. */
object PersonalCalculator {
    private const val GST_RATE = 0.18

    /** The payment due next, taken directly from the same schedule shown in loan details. */
    fun upcomingEmi(loan: PersonalLoan, today: LocalDate = LocalDate.now()): EmiRow? =
        if (loan.closed) null else schedule(loan).firstOrNull { !it.date.isBefore(today) }

    fun schedule(loan: PersonalLoan): List<EmiRow> {
        require(loan.amount > 0 && loan.tenureMonths in 1..600 && loan.annualRate >= 0)
        val rate = loan.annualRate / 1200.0
        val compound = (1.0 + rate).pow(loan.tenureMonths)
        val emi = if (rate == 0.0) loan.amount / loan.tenureMonths else loan.amount * rate * compound / (compound - 1.0)
        val originalDay = loan.firstEmiDate.dayOfMonth
        var balance = loan.amount
        return (0 until loan.tenureMonths).map { index ->
            val interest = balance * rate
            val principal = if (index == loan.tenureMonths - 1) balance else min(balance, emi - interest)
            val gst = if (loan.gstOnInterest) interest * GST_RATE else 0.0
            balance = (balance - principal).coerceAtLeast(0.0)
            val month = YearMonth.from(loan.firstEmiDate).plusMonths(index.toLong())
            EmiRow(index + 1, month.atDay(min(originalDay, month.lengthOfMonth())), principal + interest + gst,
                principal, interest, gst, balance, (1.0 - balance / loan.amount) * 100.0)
        }
    }

    fun figures(loan: PersonalLoan, asOf: LocalDate = LocalDate.now()): PersonalFigures {
        val rows = schedule(loan)
        val cutoff = if (loan.closed) loan.foreclosureDate?.let { minOf(asOf, it) } ?: asOf else asOf
        val paid = rows.takeWhile { !it.date.isAfter(cutoff) }
        val actuallyClosed = loan.closed && loan.foreclosureDate != null && !loan.foreclosureDate.isAfter(asOf)
        val received = loan.amount - loan.processingFee - if (loan.insurancePaidSeparately) 0.0 else loan.insuranceAmount
        val totalInterest = rows.sumOf { it.interest + it.gst }
        val scheduled = rows.sumOf { it.payment } + if (loan.insurancePaidSeparately) loan.insuranceAmount else 0.0
        val repaying = if (actuallyClosed) paid.sumOf { it.payment } + (loan.foreclosureAmount ?: 0.0) +
            if (loan.insurancePaidSeparately) loan.insuranceAmount else 0.0 else scheduled
        val principalPaid = if (actuallyClosed) loan.amount else paid.sumOf { it.principal }
        val interestPaid = paid.sumOf { it.interest + it.gst }
        return PersonalFigures(
            emi = if (actuallyClosed) 0.0 else rows.getOrNull(paid.size)?.payment ?: 0.0,
            received = received, scheduledRepayment = scheduled,
            repaying = repaying, extra = repaying - received, totalInterest = totalInterest,
            interestPaid = interestPaid, principalPaid = principalPaid,
            outstandingPrincipal = if (actuallyClosed) 0.0 else (loan.amount - principalPaid).coerceAtLeast(0.0),
            remainingInterest = if (actuallyClosed) 0.0 else (totalInterest - interestPaid).coerceAtLeast(0.0),
            installmentsPaid = paid.size, remainingInstallments = if (actuallyClosed) 0 else rows.size - paid.size,
            nextEmiDate = if (actuallyClosed) null else rows.getOrNull(paid.size)?.date,
            lastEmiDate = rows.last().date,
        )
    }
}

fun personalLenderSuggestions(loans: List<PersonalLoan>, query: String): List<String> {
    val typed = query.trim()
    if (typed.isEmpty()) return emptyList()
    return loans.map { it.lender.trim() }.filter { it.isNotEmpty() }
        .distinctBy { it.lowercase() }.filter { it.contains(typed, ignoreCase = true) && !it.equals(typed, ignoreCase = true) }
        .sortedWith(String.CASE_INSENSITIVE_ORDER).take(5)
}
