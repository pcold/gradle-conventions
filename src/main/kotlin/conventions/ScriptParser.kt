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
                !kotlin && at("$/") -> nodes += string("$/", "/$")
                !kotlin && char == '/' && !endsInValue(nodes) -> nodes += string("/")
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

    private fun string(open: String, close: String = open): Node {
        val start = position
        val isMultiline = open.length == 3 || '/' in open
        val escapes = when {
            open == "/" -> listOf("\\/")
            open == "$/" -> listOf("$/", "$$")
            kotlin && open.length == 3 -> emptyList()
            else -> listOf("\\")
        }
        val text = StringBuilder()
        position += open.length
        while (position < source.length && !at(close) && (isMultiline || source[position] != '\n')) {
            if (at("\${") && '\'' !in open) {
                position += 2
                nodes('}')
                text.append('$')
            } else {
                text.append(source[position])
                position = (position + if (escapes.any(::at)) 2 else 1).coerceAtMost(source.length)
            }
        }
        if (at(close)) position += close.length
        if (open.length == 3) skipWhile { it == open[0] }
        return Node(Kind.STRING, text.toString(), start until position)
    }

    private fun endsInValue(nodes: List<Node>): Boolean {
        val last = nodes.lastOrNull { it.kind != Kind.SYMBOL || it.text != "\n" } ?: return false
        return when (last.kind) {
            Kind.SYMBOL -> last.text in "+-" && source.startsWith(last.text.repeat(2), last.range.first - 1)
            Kind.WORD -> last.text !in setOf("return", "in", "case", "else", "assert")
            else -> true
        }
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
