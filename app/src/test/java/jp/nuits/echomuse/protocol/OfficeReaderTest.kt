package jp.nuits.echomuse.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class OfficeReaderTest {
    private fun zip(vararg parts: Pair<String, String>) = ByteArrayOutputStream().also { out ->
        ZipOutputStream(out).use { z -> parts.forEach { (n, t) -> z.putNextEntry(ZipEntry(n)); z.write(t.toByteArray()); z.closeEntry() } }
    }.toByteArray()

    private val main = "xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\" xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\""

    private fun book(sheet: String) = zip(
        "xl/workbook.xml" to "<workbook $main><sheets><sheet name=\"A\" sheetId=\"1\" r:id=\"rId7\"/></sheets></workbook>",
        "xl/_rels/workbook.xml.rels" to "<Relationships><Relationship Id=\"rId7\" Target=\"worksheets/sheet1.xml\"/></Relationships>",
        "xl/sharedStrings.xml" to "<sst $main><si><t>りんご&lt;</t><rPh><t>リンゴ</t></rPh></si></sst>",
        "xl/styles.xml" to "<styleSheet $main><numFmts><numFmt numFmtId=\"164\" formatCode=\"#,##0&quot;円&quot;\"/></numFmts><fonts><font/><font><b/></font></fonts>" +
            "<fills><fill><patternFill patternType=\"solid\"><fgColor rgb=\"FF203060\"/></patternFill></fill><fill/></fills>" +
            "<cellXfs><xf fontId=\"1\" fillId=\"0\"/><xf numFmtId=\"164\" fontId=\"0\" fillId=\"1\"/></cellXfs></styleSheet>",
        "xl/worksheets/sheet1.xml" to "<worksheet $main><sheetData>$sheet</sheetData><mergeCells><mergeCell ref=\"A3:B3\"/></mergeCells></worksheet>",
    )

    @Test
    fun readsAWorkbook() {
        val html = OfficeReader.html("a.xlsx", book("<row r=\"2\"><c r=\"A2\" s=\"0\" t=\"s\"><v>0</v></c><c r=\"B2\" s=\"1\"><v>1200</v></c></row>" +
            "<row r=\"3\"><c r=\"A3\" t=\"inlineStr\"><is><t>計</t></is></c></row>"))
        assertTrue(html, html.contains("<tr><td style=\"font-weight:bold;background:#203060;color:#fff;\">りんご&lt;</td><td class=n>1,200円</td></tr>"))
        assertTrue(html, html.contains("<tr><td rowspan=1 colspan=2>計</td></tr>"))
        assertFalse(html.contains("計算式"))
        assertTrue(OfficeReader.html("a.xlsx", book("<row r=\"1\"><c r=\"A1\"><f>SUM(B1:B2)</f></c></row>")).contains("=SUM(B1:B2)</td>"))
    }

    @Test
    fun writesNumbersLikeExcel() {
        fun n(v: String, code: String) = OfficeReader.number(v, "200", false, mapOf("200" to code))
        assertEquals("¥1,235", n("1234.5", "[\$¥-411]#,##0;[Red]-[\$¥-411]#,##0"))
        assertEquals("-12.5%", n("-0.125", "0.0%"))
        assertEquals("2026/12/21", n("46377", "yyyy\"年\"m\"月\"d\"日\""))
        assertEquals("2026/12/21 18:00", n("46377.75", "yyyy/mm/dd hh:mm"))
        assertEquals("0.3", OfficeReader.number("0.30000000000000004", "0", false, emptyMap()))
        assertEquals("2026/12/21", OfficeReader.number("46377", "14", false, emptyMap()))
    }

    @Test
    fun readsWordAndText() {
        val w = "xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\""
        val html = OfficeReader.html("a.docx", zip(
            "word/styles.xml" to "<w:styles $w><w:style w:styleId=\"1\"><w:name w:val=\"heading 1\"/></w:style></w:styles>",
            "word/document.xml" to "<w:document $w><w:body><w:p><w:pPr><w:pStyle w:val=\"1\"/></w:pPr><w:r><w:t>題</w:t></w:r></w:p>" +
                "<w:p><w:r><w:rPr><w:b/></w:rPr><w:t>太</w:t></w:r><w:r><w:t>字</w:t></w:r></w:p><w:tbl><w:tr><w:tc><w:p><w:r><w:t>x</w:t></w:r></w:p></w:tc></w:tr></w:tbl></w:body></w:document>",
        ))
        assertTrue(html, html.contains("<h1>題</h1><p><b>太</b>字</p><table><tr><td><p>x</p></td></tr></table>"))
        assertEquals(listOf(listOf("a", "b,\"c"), listOf("1", "")), OfficeReader.csv("a,\"b,\"\"c\"\n1,\n"))
        assertTrue(OfficeReader.html("a.csv", "値段".toByteArray(charset("windows-31j"))).contains("<td>値段</td>"))
    }

    @Test
    fun damagedFilesAreRefused() {
        assertThrows(IOException::class.java) { OfficeReader.html("a.xlsx", "not a zip".toByteArray()) }
        assertThrows(IOException::class.java) { OfficeReader.html("a.docx", zip("word/document.xml" to "<!DOCTYPE x><x/>")) }
        assertThrows(IOException::class.java) { OfficeReader.html("a.docx", zip("word/document.xml" to "<w:document")) }
    }
}
