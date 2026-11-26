package app.immichtv.ui.settings

/** One paragraph of the licenses text, with the heading it comes under when it is the first one below it. */
data class NoticeEntry(val heading: String?, val text: String)

/**
 * Splits `res/raw/notice.txt` into paragraphs: they are separated by blank lines and a line starting with `# ` is a
 * heading, which is attached to the paragraph after it (a heading without one is dropped). Single line breaks inside
 * a paragraph are kept. Each entry is one stop for the D-pad in the licenses panel.
 */
internal object NoticeParser {
    fun parse(text: String): List<NoticeEntry> {
        val entries = mutableListOf<NoticeEntry>()
        var heading: String? = null
        text.replace("\r\n", "\n")
            .split(Regex("\n{2,}"))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .forEach { chunk ->
                if (chunk.startsWith("# ")) {
                    val lines = chunk.lines()
                    heading = lines.first().removePrefix("# ").trim()
                    val rest = lines.drop(1).joinToString("\n").trim()
                    if (rest.isNotEmpty()) {
                        entries += NoticeEntry(heading, rest)
                        heading = null
                    }
                } else {
                    entries += NoticeEntry(heading, chunk)
                    heading = null
                }
            }
        return entries
    }
}
