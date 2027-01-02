package dev.pmcb.conventions

internal object KotlinHeader {
    private const val SEGMENT = """(?:`[^`\n]*`|[^\s.;/`]+)"""
    private val segment = Regex(SEGMENT)
    private val commentMark = Regex("""/\*|\*/""")
    private val token = Regex(
        """//[^\n]*|/\*|"{3}.*?"{3}|"(?:\\.|[^"\\\n]++)*+"|'\\?.'|`[^`\n]*`|\bpackage\s+($SEGMENT(?:\s*\.\s*$SEGMENT)*)""",
        RegexOption.DOT_MATCHES_ALL,
    )

    fun packageSegments(text: String): List<String> {
        var match = token.find(text)
        while (match != null) {
            match.groups[1]?.let { name -> return segment.findAll(name.value).map { it.value.trim('`') }.toList() }
            val next = match.range.last + 1
            match = token.find(text, if (match.value == "/*") commentEnd(text, next) else next)
        }
        return emptyList()
    }

    private fun commentEnd(text: String, start: Int): Int {
        var depth = 1
        val end = commentMark.findAll(text, start).firstOrNull {
            depth += if (it.value == "/*") 1 else -1
            depth == 0
        }
        return end?.let { it.range.last + 1 } ?: text.length
    }
}
