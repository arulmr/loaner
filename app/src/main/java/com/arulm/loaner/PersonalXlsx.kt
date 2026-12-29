package com.arulm.loaner

import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

object PersonalXlsx {
    val columns = linkedMapOf(
        "name" to "Loan Name", "lender" to "Bank/NBFC Name", "principal" to "Total Principal",
        "outstanding" to "Outstanding Principal", "emi" to "EMI Amount", "tenure" to "Total Tenure",
        "remaining" to "Remaining Tenure",
    )

    fun generate(loans: List<PersonalLoan>, selectedColumns: Set<String>, asOf: LocalDate): ByteArray {
        require(selectedColumns.isNotEmpty()) { "Select at least one column" }
        val keys = columns.keys.filter { it in selectedColumns }
        val rows = listOf(keys.map { columns.getValue(it) }) + loans.map { loan ->
            val figures = PersonalCalculator.figures(loan, asOf)
            keys.map { key -> when (key) {
                "name" -> loan.name; "lender" -> loan.lender; "principal" -> loan.amount
                "outstanding" -> figures.outstandingPrincipal; "emi" -> PersonalCalculator.upcomingEmi(loan)?.payment ?: 0.0
                "tenure" -> loan.tenureMonths; else -> figures.remainingInstallments
            } }
        }
        val sheet = buildString {
            append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>")
            append("<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\"><sheetData>")
            rows.forEachIndexed { rowIndex, values ->
                append("<row r=\"${rowIndex + 1}\">")
                values.forEachIndexed { columnIndex, value ->
                    val address = "${('A'.code + columnIndex).toChar()}${rowIndex + 1}"
                    when (value) {
                        is Number -> append("<c r=\"$address\"><v>$value</v></c>")
                        else -> append("<c r=\"$address\" t=\"inlineStr\"><is><t>${xml(value.toString())}</t></is></c>")
                    }
                }
                append("</row>")
            }
            append("</sheetData></worksheet>")
        }
        val output = ByteArrayOutputStream()
        ZipOutputStream(output).use { zip ->
            fun entry(name: String, content: String) {
                zip.putNextEntry(ZipEntry(name)); zip.write(content.toByteArray(Charsets.UTF_8)); zip.closeEntry()
            }
            entry("[Content_Types].xml", """<?xml version="1.0" encoding="UTF-8"?><Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/><Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/></Types>""")
            entry("_rels/.rels", """<?xml version="1.0" encoding="UTF-8"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/></Relationships>""")
            entry("xl/workbook.xml", """<?xml version="1.0" encoding="UTF-8"?><workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><sheets><sheet name="Personal Loans" sheetId="1" r:id="rId1"/></sheets></workbook>""")
            entry("xl/_rels/workbook.xml.rels", """<?xml version="1.0" encoding="UTF-8"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/></Relationships>""")
            entry("xl/worksheets/sheet1.xml", sheet)
        }
        return output.toByteArray()
    }

    private fun xml(value: String) = value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        .replace("\"", "&quot;").replace("'", "&apos;")
}
