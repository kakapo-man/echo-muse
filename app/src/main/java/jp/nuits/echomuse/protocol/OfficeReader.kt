package jp.nuits.echomuse.protocol

import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.math.BigDecimal
import java.math.RoundingMode
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Base64
import java.util.Locale
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory

/** Turns Excel, Word and text files into a plain page for this screen: contents and simple marks, not the exact looks. */
object OfficeReader {
    private const val MAX_PART_BYTES = 8 * 1024 * 1024
    private const val MAX_ALL_BYTES = 24 * 1024 * 1024
    private const val MAX_ROWS = 500
    private const val MAX_COLUMNS = 40

    fun canRead(path: String) = extension(path) in setOf("xlsx", "docx", "csv", "txt", "md")

    private fun extension(path: String) = path.substringAfterLast('/').substringAfterLast('.', "").lowercase()

    fun html(path: String, bytes: ByteArray): String {
        val body = try {
            when (extension(path)) {
                "xlsx" -> Workbook(unzip(bytes)).html()
                "docx" -> Word(unzip(bytes)).html()
                "csv" -> table(csv(text(bytes)).take(MAX_ROWS).map { row -> row.take(MAX_COLUMNS).map { "<td>${escape(it)}</td>" } })
                else -> "<pre>${escape(text(bytes))}</pre>"
            }
        } catch (e: IOException) {
            throw e
        } catch (e: Exception) {
            throw IOException("the file cannot be read (${e.javaClass.simpleName})")
        }
        return "<!DOCTYPE html><html><head><meta charset=\"utf-8\"><style>$STYLE</style></head><body>$body</body></html>"
    }

    private const val STYLE = "body{font:20px sans-serif;margin:18px;color:#111;background:#fff;line-height:1.5}" +
        "table{border-collapse:collapse;margin:8px 0 24px}td{border:1px solid #b9c0cc;padding:6px 12px;vertical-align:top}" +
        ".n{text-align:right;white-space:nowrap}h1{font-size:32px}h2{font-size:26px}h3{font-size:22px}" +
        "pre{white-space:pre-wrap;font:20px sans-serif}img{max-width:100%}p{margin:8px 0}.note{color:#8a5a00}@media print{body{font-size:11pt}}"

    private fun table(rows: List<List<String>>) = rows.joinToString("", "<table>", "</table>") { it.joinToString("", "<tr>", "</tr>") }

    private fun escape(value: String) =
        value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace("\n", "<br>")

    /** UTF-8, or what Japanese Excel writes. */
    private fun text(bytes: ByteArray): String = try {
        Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString().removePrefix("\uFEFF")
    } catch (_: CharacterCodingException) {
        String(bytes, Charset.forName("windows-31j"))
    }.replace("\r\n", "\n")

    internal fun csv(text: String): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        var row = mutableListOf<String>()
        val cell = StringBuilder()
        var quoted = false
        var i = 0
        while (i < text.length) {
            val c = text[i]
            when {
                quoted && c == '"' && text.getOrNull(i + 1) == '"' -> { cell.append('"'); i++ }
                c == '"' && (quoted || cell.isEmpty()) -> quoted = !quoted
                !quoted && c == ',' -> { row.add(cell.toString()); cell.clear() }
                !quoted && c == '\n' -> { row.add(cell.toString()); cell.clear(); rows.add(row); row = mutableListOf() }
                else -> cell.append(c)
            }
            i++
        }
        if (cell.isNotEmpty() || row.isNotEmpty()) rows.add(row + cell.toString())
        return rows
    }

    private fun unzip(bytes: ByteArray): Map<String, ByteArray> {
        val parts = HashMap<String, ByteArray>()
        var all = 0
        ZipInputStream(bytes.inputStream()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                val name = entry.name.trimStart('/')
                val out = ByteArrayOutputStream()
                val buffer = ByteArray(16 * 1024)
                while (true) {
                    val n = zip.read(buffer)
                    if (n < 0) break
                    all += n
                    if (out.size() + n > MAX_PART_BYTES || all > MAX_ALL_BYTES) throw IOException("file too large")
                    out.write(buffer, 0, n)
                }
                parts[name] = out.toByteArray()
            }
        }
        if (parts.isEmpty()) throw IOException("the file is damaged")
        return parts
    }

    private fun xml(parts: Map<String, ByteArray>, name: String): Element? {
        val bytes = parts[name] ?: return null
        // Office files have no DTD; one could pull in other files.
        if (String(bytes, 0, minOf(bytes.size, 2_000), Charsets.ISO_8859_1).contains("<!DOCTYPE")) throw IOException("the file is damaged")
        val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        return factory.newDocumentBuilder().parse(bytes.inputStream()).documentElement
    }

    private fun Node.children(): List<Element> = (0 until childNodes.length).mapNotNull { childNodes.item(it) as? Element }
    private fun Element.kids(name: String) = children().filter { it.localName == name }
    private fun Element.kid(name: String) = children().firstOrNull { it.localName == name }
    private fun Element.all(name: String): List<Element> = getElementsByTagNameNS("*", name).let { list -> (0 until list.length).map { list.item(it) as Element } }

    /** An attribute by its name without the prefix. */
    private fun Element.attr(name: String): String? =
        (0 until attributes.length).map { attributes.item(it) }.firstOrNull { it.localName == name || it.nodeName == name }?.nodeValue

    private fun relations(parts: Map<String, ByteArray>, name: String, folder: String): Map<String, String> =
        xml(parts, name)?.kids("Relationship").orEmpty().associate {
            val target = it.getAttribute("Target")
            it.getAttribute("Id") to if (target.startsWith("/")) target.drop(1) else "$folder/$target"
        }

    private class Workbook(private val parts: Map<String, ByteArray>) {
        private val shared = xml(parts, "xl/sharedStrings.xml")?.kids("si").orEmpty().map(::words)
        private val book = xml(parts, "xl/workbook.xml") ?: throw IOException("the file is damaged")
        private val date1904 = book.kid("workbookPr")?.attr("date1904") in setOf("1", "true")
        private val styles = xml(parts, "xl/styles.xml")
        private val formats = styles?.kid("numFmts")?.kids("numFmt").orEmpty().associate { it.attr("numFmtId") to it.attr("formatCode").orEmpty() }
        private val bold = styles?.kid("fonts")?.kids("font").orEmpty().map { f -> f.kid("b").let { it != null && it.attr("val") !in setOf("0", "false") } }
        private val fills = styles?.kid("fills")?.kids("fill").orEmpty().map { f ->
            f.kid("patternFill")?.takeIf { it.attr("patternType") == "solid" }?.kid("fgColor")?.attr("rgb")?.takeLast(6)?.takeIf { Regex("[0-9A-Fa-f]{6}").matches(it) }
        }
        private val cellStyles = styles?.kid("cellXfs")?.kids("xf").orEmpty()
        private var unknown = false

        private fun words(e: Element): String = e.children().joinToString("") {
            when (it.localName) { "t" -> it.textContent; "r" -> words(it); else -> "" } // without the reading aids (rPh)
        }

        fun html(): String {
            val files = relations(parts, "xl/_rels/workbook.xml.rels", "xl")
            val sheets = book.kid("sheets")?.kids("sheet").orEmpty().filter { it.attr("state") in setOf(null, "visible") }
            val out = sheets.joinToString("") { sheet ->
                val root = files[sheet.attr("id")]?.let { xml(parts, it) }
                val title = if (sheets.size > 1) "<h2>${escape(sheet.attr("name").orEmpty())}</h2>" else ""
                title + (root?.let(::sheet) ?: "")
            }
            return if (unknown) "<p class=note>計算式のうち結果が保存されていないものは、式のまま出しています。右の「PDF」を押すと計算した結果で見られます。</p>$out" else out
        }

        private fun sheet(root: Element): String {
            val spans = HashMap<Pair<Int, Int>, Pair<Int, Int>>()
            val covered = HashSet<Pair<Int, Int>>()
            root.kid("mergeCells")?.kids("mergeCell").orEmpty().forEach { m ->
                val (from, to) = m.attr("ref").orEmpty().split(':').takeIf { it.size == 2 }?.map(::place) ?: return@forEach
                spans[from] = (minOf(to.first, MAX_ROWS) - from.first + 1).coerceAtLeast(1) to (minOf(to.second, MAX_COLUMNS) - from.second + 1).coerceAtLeast(1)
                for (r in from.first..minOf(to.first, MAX_ROWS)) for (c in from.second..minOf(to.second, MAX_COLUMNS)) if (r to c != from) covered.add(r to c)
            }
            val cells = HashMap<Pair<Int, Int>, Element>()
            var row = 0
            root.kid("sheetData")?.kids("row").orEmpty().forEach { r ->
                row = r.attr("r")?.toIntOrNull() ?: (row + 1)
                var column = 0
                r.kids("c").forEach { c ->
                    column = c.attr("r")?.let { place(it).second } ?: (column + 1)
                    if (row <= MAX_ROWS && column <= MAX_COLUMNS && (c.kid("v") != null || c.kid("f") != null || c.kid("is") != null)) cells[row to column] = c
                }
            }
            if (cells.isEmpty()) return "<p>（空のシート）</p>"
            val rows = cells.keys.minOf { it.first }..cells.keys.maxOf { it.first }
            val columns = cells.keys.minOf { it.second }..cells.keys.maxOf { it.second }
            return table(rows.map { r ->
                columns.filter { (r to it) !in covered }.map { c ->
                    val span = spans[r to c]?.let { " rowspan=${it.first} colspan=${it.second}" }.orEmpty()
                    cells[r to c]?.let { cell(it, span) } ?: "<td$span></td>"
                }
            })
        }

        private fun place(ref: String): Pair<Int, Int> {
            val letters = ref.takeWhile { it.isLetter() }
            return (ref.drop(letters.length).toIntOrNull() ?: 0) to letters.uppercase().fold(0) { n, ch -> n * 26 + (ch - 'A' + 1) }
        }

        private fun cell(c: Element, span: String): String {
            val style = c.attr("s")?.toIntOrNull()?.let(cellStyles::getOrNull)
            val value = c.kid("v")?.textContent.orEmpty()
            val formula = c.kid("f")?.textContent.orEmpty()
            val type = c.attr("t") ?: "n"
            val number = type == "n" && value.isNotEmpty()
            val shown = when {
                type == "s" -> shared.getOrNull(value.toIntOrNull() ?: -1).orEmpty()
                type == "inlineStr" -> c.kid("is")?.let(::words).orEmpty()
                value.isEmpty() && formula.isNotEmpty() -> "=$formula".also { unknown = true }
                type == "b" -> if (value == "1") "TRUE" else "FALSE"
                number -> number(value, style?.attr("numFmtId").orEmpty(), date1904, formats)
                else -> value
            }
            val fill = style?.attr("fillId")?.toIntOrNull()?.let(fills::getOrNull)
            val css = buildString {
                if (style?.attr("fontId")?.toIntOrNull()?.let(bold::getOrNull) == true) append("font-weight:bold;")
                if (fill != null) {
                    val (r, g, b) = fill.chunked(2).map { it.toInt(16) }
                    append("background:#$fill;color:${if (r * 299 + g * 587 + b * 114 > 140_000) "#111" else "#fff"};")
                }
            }
            return "<td$span${if (number) " class=n" else ""}${if (css.isEmpty()) "" else " style=\"$css\""}>${escape(shown)}</td>"
        }
    }

    private val BUILT_IN = mapOf("1" to "0", "2" to "0.00", "3" to "#,##0", "4" to "#,##0.00", "9" to "0%", "10" to "0.00%",
        "37" to "#,##0", "38" to "#,##0", "39" to "#,##0.00", "40" to "#,##0.00", "5" to "\"¥\"#,##0", "6" to "\"¥\"#,##0", "7" to "\"¥\"#,##0.00", "8" to "\"¥\"#,##0.00")

    /** The usual formats: thousands, decimals, percent, units before and after, dates and times. */
    internal fun number(value: String, id: String, date1904: Boolean, formats: Map<String?, String>): String {
        val exact = value.toBigDecimalOrNull() ?: return value
        val builtInDate = when (id.toIntOrNull()) { in 14..17, in 27..31, in 50..58 -> "y/m/d"; 22 -> "y/m/d h:mm"; in 18..21, in 45..47 -> "h:mm"; else -> null }
        val code = (formats[id] ?: builtInDate ?: BUILT_IN[id] ?: "").substringBefore(';')
        // Colours and conditions go; a currency such as [$¥-411] stays.
        val plain = code.replace(Regex("\\[\\$([^\\]-]*)[^\\]]*]"), "\"$1\"").replace(Regex("\\[[^\\]]*]"), "").replace(Regex("[_*]."), "")
        val bare = plain.replace(Regex("\"[^\"]*\"|\\\\."), "")
        if (bare.any { it in "yYdDhHsS" } && !bare.contains('#')) return date(exact, bare.lowercase(), date1904)
        if (plain.isEmpty() || bare.equals("General", true) || bare.none { it in "0#?" }) {
            return exact.round(java.math.MathContext(12)).stripTrailingZeros().toPlainString()
        }
        val tokens = Regex("\"([^\"]*)\"|\\\\(.)|([^\"\\\\])").findAll(plain).toList()
        val digit = { m: MatchResult -> m.groupValues[3].isNotEmpty() && m.groupValues[3] in "0#?" }
        val first = tokens.indexOfFirst(digit)
        val last = tokens.indexOfLast(digit)
        fun words(part: List<MatchResult>) = part.joinToString("") { it.groupValues[1] + it.groupValues[2] + it.groupValues[3].trim(',', '.') }
        val pattern = tokens.subList(first, last + 1).joinToString("") { it.groupValues[3] }
        val decimals = pattern.substringAfter('.', "").count { it in "0#?" }
        val scaled = (if (bare.contains('%')) exact.movePointRight(2) else exact).setScale(decimals, RoundingMode.HALF_UP)
        val digits = DecimalFormat((if (pattern.contains(',')) "#,##0" else "0") + if (decimals > 0) "." + "0".repeat(decimals) else "", DecimalFormatSymbols(Locale.US))
        return (if (scaled.signum() < 0) "-" else "") + words(tokens.take(first)) + digits.format(scaled.abs()) + words(tokens.drop(last + 1))
    }

    private fun date(value: BigDecimal, code: String, date1904: Boolean): String {
        val seconds = value.multiply(BigDecimal(86_400)).setScale(0, RoundingMode.HALF_UP).toLong()
        val at = (if (date1904) LocalDateTime.of(1904, 1, 1, 0, 0) else LocalDateTime.of(1899, 12, 30, 0, 0)).plusSeconds(seconds)
        val time = 'h' in code || 's' in code
        val day = 'y' in code || 'd' in code
        val pattern = listOfNotNull(if (day) (if ('y' in code) "yyyy/" else "") + (if ('d' in code) "M/d" else "M") else null, if (time) "H:mm" else null).joinToString(" ")
        return at.format(DateTimeFormatter.ofPattern(pattern))
    }

    private class Word(private val parts: Map<String, ByteArray>) {
        private val links = relations(parts, "word/_rels/document.xml.rels", "word")
        private val headings = xml(parts, "word/styles.xml")?.kids("style").orEmpty().mapNotNull { s ->
            val name = s.kid("name")?.attr("val").orEmpty().lowercase()
            val level = if (name == "title") 1 else Regex("heading (\\d)").matchEntire(name)?.groupValues?.get(1)?.toInt()
            level?.let { s.attr("styleId") to it.coerceAtMost(3) }
        }.toMap()

        fun html(): String = blocks(xml(parts, "word/document.xml")?.kid("body") ?: throw IOException("the file is damaged"))

        private fun blocks(parent: Element): String = parent.children().joinToString("") {
            when (it.localName) {
                "p" -> paragraph(it)
                "tbl" -> table(it.kids("tr").map { row -> row.kids("tc").map { cell ->
                    val span = cell.kid("tcPr")?.kid("gridSpan")?.attr("val")?.toIntOrNull()
                    "<td${span?.let { n -> " colspan=$n" }.orEmpty()}>${blocks(cell)}</td>"
                } })
                "sdt" -> it.kid("sdtContent")?.let(::blocks).orEmpty()
                else -> ""
            }
        }

        private fun paragraph(p: Element): String {
            val style = p.kid("pPr")
            val level = headings[style?.kid("pStyle")?.attr("val")]
            val listed = style?.kid("numPr") != null || style?.kid("pStyle")?.attr("val").orEmpty().startsWith("List")
            val tag = level?.let { "h$it" } ?: "p"
            return "<$tag>${if (listed && level == null) "・" else ""}${runs(p)}</$tag>"
        }

        private fun runs(parent: Element): String = parent.children().joinToString("") {
            when (it.localName) {
                "r" -> run(it)
                "hyperlink", "ins", "smartTag" -> runs(it)
                "sdt" -> it.kid("sdtContent")?.let(::runs).orEmpty()
                else -> ""
            }
        }

        private fun run(r: Element): String {
            val words = r.children().joinToString("") {
                when (it.localName) {
                    "t" -> escape(it.textContent)
                    "tab" -> "&emsp;"
                    "br", "cr" -> "<br>"
                    "drawing" -> it.all("blip").joinToString("") { blip -> picture(blip.attr("embed")) }
                    else -> ""
                }
            }
            val bold = r.kid("rPr")?.kid("b")?.let { it.attr("val") !in setOf("0", "false") } ?: false
            return if (bold && words.isNotEmpty()) "<b>$words</b>" else words
        }

        private fun picture(id: String?): String {
            val name = links[id] ?: return ""
            val type = when (name.substringAfterLast('.').lowercase()) { "png" -> "png"; "jpg", "jpeg" -> "jpeg"; "gif" -> "gif"; else -> return "" }
            val bytes = parts[name]?.takeIf { it.size <= 3 * 1024 * 1024 } ?: return ""
            return "<img src=\"data:image/$type;base64,${Base64.getEncoder().encodeToString(bytes)}\">"
        }
    }
}
