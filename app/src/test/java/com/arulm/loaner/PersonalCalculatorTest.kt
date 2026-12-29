package com.arulm.loaner

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.util.zip.ZipInputStream

class PersonalCalculatorTest {
    private val loan = PersonalLoan(
        name = "Sample", lender = "Bank", amount = 420_000.0, processingFee = 4_906.0,
        annualRate = 11.21, tenureMonths = 72, firstEmiDate = LocalDate.of(2023, 9, 10),
    )

    @Test fun referenceEmiAndNetReceived() {
        val figures = PersonalCalculator.figures(loan, LocalDate.of(2023, 9, 9))
        assertEquals(8_039.56, figures.emi, 0.01)
        assertEquals(415_094.0, figures.received, 0.01)
        assertEquals(0, figures.installmentsPaid)
        assertEquals(420_000.0, figures.outstandingPrincipal, 0.01)
    }

    @Test fun asOfDateAdvancesScheduleAndForeclosureKeepsHistory() {
        val cutoff = LocalDate.of(2026, 9, 7)
        val before = PersonalCalculator.figures(loan, cutoff)
        assertEquals(36, before.installmentsPaid)
        val closed = loan.copy(closed = true, foreclosureAmount = 246_673.0, foreclosureDate = cutoff)
        val after = PersonalCalculator.figures(closed, LocalDate.of(2026, 12, 29))
        assertEquals(536_097.2, after.repaying, 0.02)
        assertEquals(0.0, after.outstandingPrincipal, 0.01)
        assertEquals(0.0, after.remainingInterest, 0.01)
        assertEquals(36, after.installmentsPaid)
    }

    @Test fun monthEndAndZeroRateAreHandled() {
        val rows = PersonalCalculator.schedule(loan.copy(amount = 300.0, annualRate = 0.0, tenureMonths = 3,
            firstEmiDate = LocalDate.of(2024, 1, 31)))
        assertEquals(LocalDate.of(2024, 2, 29), rows[1].date)
        assertEquals(LocalDate.of(2024, 3, 31), rows[2].date)
        assertEquals(100.0, rows[0].payment, 0.01)
        assertEquals(0.0, rows.last().balance, 0.01)
    }

    @Test fun feesInsuranceAndGstAffectTotals() {
        val included = PersonalCalculator.figures(loan.copy(insuranceAmount = 10_000.0, gstOnInterest = true))
        val separate = PersonalCalculator.figures(loan.copy(insuranceAmount = 10_000.0, insurancePaidSeparately = true))
        assertEquals(405_094.0, included.received, 0.01)
        assertEquals(415_094.0, separate.received, 0.01)
        assertTrue(separate.repaying > PersonalCalculator.figures(loan).repaying)
        assertTrue(included.totalInterest > PersonalCalculator.figures(loan).totalInterest)
    }

    @Test fun gstLoanUsesUpcomingEmiForFiguresAndTotals() {
        val taxed = loan.copy(gstOnInterest = true)
        val schedule = PersonalCalculator.schedule(taxed)
        val beforeFirst = PersonalCalculator.figures(taxed, schedule.first().date.minusDays(1))
        val afterFirst = PersonalCalculator.figures(taxed, schedule.first().date)
        assertEquals(schedule.first().payment, beforeFirst.emi, 0.001)
        assertEquals(schedule[1].payment, afterFirst.emi, 0.001)
        assertTrue(afterFirst.emi < beforeFirst.emi)
        assertEquals(0.0, PersonalCalculator.figures(taxed, schedule.last().date).emi, 0.001)
        assertEquals(0.0, PersonalCalculator.figures(taxed.copy(closed = true, foreclosureDate = schedule.first().date), schedule[1].date).emi, 0.001)
    }

    @Test fun upcomingEmiComesFromNextDatedScheduleRow() {
        val taxed = loan.copy(gstOnInterest = true)
        val rows = PersonalCalculator.schedule(taxed)
        val today = rows[5].date.minusDays(1)
        val upcoming = PersonalCalculator.upcomingEmi(taxed, today)
        assertEquals(rows[5], upcoming)
        assertTrue(upcoming!!.payment < rows.first().payment)
        assertEquals(rows[5], PersonalCalculator.upcomingEmi(taxed, rows[5].date))
        assertEquals(rows[6], PersonalCalculator.upcomingEmi(taxed, rows[5].date.plusDays(1)))
        assertEquals(null, PersonalCalculator.upcomingEmi(taxed, rows.last().date.plusDays(1)))
        assertEquals(null, PersonalCalculator.upcomingEmi(taxed.copy(closed = true), today))
    }

    @Test fun upcomingEmiIgnoresHistoricalOutstandingDate() {
        val taxed = loan.copy(gstOnInterest = true)
        val rows = PersonalCalculator.schedule(taxed)
        val historical = PersonalCalculator.figures(taxed, rows.first().date.minusDays(1))
        val upcoming = PersonalCalculator.upcomingEmi(taxed, rows[5].date.minusDays(1))
        assertEquals(rows.first().payment, historical.emi, 0.001)
        assertEquals(rows[5].payment, upcoming!!.payment, 0.001)
    }

    @Test fun existingLendersSuggestMatchesWithoutDuplicates() {
        val loans = listOf(loan.copy(lender = "HDFC Bank"), loan.copy(lender = "hdfc bank"), loan.copy(lender = "ICICI Bank"))
        assertEquals(listOf("HDFC Bank"), personalLenderSuggestions(loans, "hdf"))
        assertTrue(personalLenderSuggestions(loans, "HDFC Bank").isEmpty())
    }

    @Test fun personalBackupIsEncryptedAndCannotBeReadAsGold() {
        val original = PersonalData(listOf(loan)).toJson().toString()
        val encrypted = PersonalVault.encrypt(original, "example-key-123")
        assertFalse(encrypted.contains("Sample"))
        assertEquals(loan, personalDataFromJson(PersonalVault.decrypt(encrypted, "example-key-123")).loans.single())
        assertTrue(runCatching { PersonalVault.decrypt(encrypted, "wrong-key") }.isFailure)
        assertTrue(runCatching { appDataFromJson(original) }.isFailure)
    }

    @Test fun xlsxContainsExpectedWorkbookAndSelectedColumns() {
        val bytes = PersonalXlsx.generate(listOf(loan), setOf("name", "emi"), LocalDate.of(2026, 12, 29))
        val parts = mutableMapOf<String, String>()
        ZipInputStream(bytes.inputStream()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                parts[entry.name] = zip.readBytes().toString(Charsets.UTF_8)
            }
        }
        assertTrue(parts.containsKey("xl/workbook.xml"))
        assertTrue(parts.getValue("xl/worksheets/sheet1.xml").contains("Sample"))
        assertTrue(parts.getValue("xl/worksheets/sheet1.xml").contains("EMI Amount"))
        assertFalse(parts.getValue("xl/worksheets/sheet1.xml").contains("Bank/NBFC Name"))
    }
}
