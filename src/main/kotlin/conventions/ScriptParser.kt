package conventions

internal enum class Kind { WORD, SYMBOL, STRING, BLOCK }

internal data class Node(val kind: Kind, val text: String, val range: IntRange, val children: List<Node> = emptyList())

internal class ScriptParser(private val source: String, private val kotlin: Boolean) {
    private var position = 0

    fun nodes(close: Char? = null): List<Node> {
        val nodes = mutableListOf<Node>()
        while (position < source.length) {
            val start = position
            val char = source[start]
            when {
                char == close -> return nodes.also { position++ }
                at("//") -> skipWhile { it != '\n' }
                at("/*") -> skipComment()
                at("\\\n") -> position += 2
                char != '\n' && char.isWhitespace() -> position++
                char == '"' || char == '\'' -> nodes += string("$char".repeat(if (at("$char$char$char")) 3 else 1))
                !kotlin && char == '/' && nodes.lastOrNull().let { it == null || it.kind == Kind.SYMBOL } -> nodes += string("/")
                char.isWordPart() -> {
                    skipWhile { it.isWordPart() }
                    nodes += Node(Kind.WORD, source.substring(start, position), start until position)
                }
                char in "([{" -> {
                    position++
                    val children = nodes(")]}"["([{".indexOf(char)])
                    nodes += Node(Kind.BLOCK, "$char", start until position, children)
                }
                else -> nodes += Node(Kind.SYMBOL, "$char", start..position++)
            }
        }
        return nodes
    }

    private fun string(open: String): Node {
        val start = position
        val isRaw = open == "/" || (kotlin && open.length == 3)
        val text = StringBuilder()
        position += open.length
        while (position < source.length && !at(open) && (open.length == 3 || source[position] != '\n')) {
            if (at("\${") && '\'' !in open) {
                position += 2
                nodes('}')
                text.append('$')
            } else {
                val isEscape = if (isRaw) open == "/" && at("\\/") else at("\\")
                text.append(source[position])
                position = (position + if (isEscape) 2 else 1).coerceAtMost(source.length)
            }
        }
        if (at(open)) position += open.length
        if (open.length == 3) skipWhile { it == open[0] }
        return Node(Kind.STRING, text.toString(), start until position)
    }

    private fun skipComment() {
        var depth = 0
        do {
            val opens = at("/*") && (kotlin || depth == 0)
            val closes = !opens && at("*/")
            depth += if (opens) 1 else if (closes) -1 else 0
            position += if (opens || closes) 2 else 1
        } while (depth > 0 && position < source.length)
    }

    private fun skipWhile(matches: (Char) -> Boolean) {
        while (position < source.length && matches(source[position])) position++
    }

    private fun at(text: String): Boolean = source.startsWith(text, position)

    private fun Char.isWordPart(): Boolean = isLetterOrDigit() || this == '_'
}
