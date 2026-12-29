package conventions

internal enum class Kind { WORD, SYMBOL, STRING, BLOCK }

internal data class Node(val kind: Kind, val text: String, val range: IntRange, val children: List<Node> = emptyList())

internal class ScriptParser(private val source: String, private val kotlin: Boolean) {
    private var position = 0

    fun parse(): List<Node> = nodes(null)

    private fun nodes(close: Char?): List<Node> {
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
                char == '"' || char == '\'' -> nodes += string(char)
                char.isWordPart() -> nodes += word()
                char == '`' -> {
                    position++
                    skipWhile { it != '`' }
                    nodes += Node(Kind.WORD, source.substring(start + 1, position), start..position++)
                }
                char in "([{" -> {
                    position++
                    val children = nodes(")]}"["([{".indexOf(char)])
                    nodes += Node(Kind.BLOCK, char.toString(), start until position, children)
                }
                else -> nodes += Node(Kind.SYMBOL, char.toString(), start..position++)
            }
        }
        return nodes
    }

    private fun string(quote: Char): Node {
        val start = position
        val multiline = at(quote.toString().repeat(3))
        val delimiter = quote.toString().repeat(if (multiline) 3 else 1)
        val parts = mutableListOf<Node>()
        position += delimiter.length
        while (position < source.length && !at(delimiter) && (multiline || source[position] != '\n')) {
            val partStart = position
            val next = source.getOrElse(position + 1) { ' ' }
            if (quote == '"' && source[position] == '$' && (next == '{' || next == '_' || next.isLetter())) {
                position += if (next == '{') 2 else 1
                val code = if (next == '{') nodes('}') else reference()
                parts += Node(Kind.BLOCK, "$", partStart until position, code)
            } else {
                position += if (source[position] == '\\' && !(kotlin && multiline)) 2 else 1
                position = position.coerceAtMost(source.length)
                parts += Node(Kind.WORD, source.substring(partStart, position), partStart until position)
            }
        }
        if (at(delimiter)) position += delimiter.length
        if (multiline) skipWhile { it == quote }
        return Node(Kind.STRING, parts.joinToString("") { it.text }, start until position, parts)
    }

    private fun reference(): List<Node> {
        val nodes = mutableListOf(word())
        while (!kotlin && at(".") && source.getOrElse(position + 1) { ' ' }.isLetter()) {
            nodes += Node(Kind.SYMBOL, ".", position..position++)
            nodes += word()
        }
        return nodes
    }

    private fun word(): Node {
        val start = position
        skipWhile { it.isWordPart() }
        return Node(Kind.WORD, source.substring(start, position), start until position)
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
