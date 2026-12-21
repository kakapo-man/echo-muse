package jp.nuits.echomuse.protocol

/** Files Muse makes that this device shows only after Muse has turned them into a PDF. */
object OfficeFile {
    private val KINDS = mapOf(
        "pptx" to "スライド", "ppt" to "スライド", "odp" to "スライド", "key" to "スライド",
        "xlsx" to "表（Excel）", "xls" to "表（Excel）", "ods" to "表", "csv" to "表",
        "docx" to "文書（Word）", "doc" to "文書（Word）", "odt" to "文書", "rtf" to "文書", "md" to "文書", "txt" to "文書", "html" to "文書",
    )

    private fun extension(path: String) = path.substringAfterLast('/').substringAfterLast('.', "").lowercase()

    fun isPdf(path: String) = extension(path) == "pdf"

    /** Null when it cannot become a PDF, such as an archive. */
    fun kind(path: String): String? = KINDS[extension(path)]

    fun request(path: String): String =
        "「${path.substringAfterLast('/')}」（場所: $path）を PDF にして、この Echo に document.show で表示してください。" +
            "見た目は元のまま、表は横幅が1ページに収まるようにしてください。元のファイルは残してください。"
}
