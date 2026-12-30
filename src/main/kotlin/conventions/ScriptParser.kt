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
                !kotlin && char == '/' && !nodes.lastOrNull().isOperand() -> nodes += string("/")
                char.isWordPart() -> nodes += word()
                char == '`' -> nodes += string("`").copy(kind = Kind.WORD, children = emptyList())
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
        val isSlashy = '/' in open
        val isRaw = isSlashy || (kotlin && open.length == 3)
        val parts = mutableListOf<Node>()
        position += open.length
        while (position < source.length && !at(close) && (isSlashy || open.length == 3 || source[position] != '\n')) {
            val partStart = position
            val next = source.getOrElse(position + 1) { ' ' }
            if ((isSlashy || '"' in open) && source[position] == '$' && (next == '{' || next == '_' || next.isLetter())) {
                position += if (next == '{') 2 else 1
                val code = if (next == '{') nodes('}') else reference()
                parts += Node(Kind.BLOCK, "$", partStart until position, code)
            } else {
                val isEscape = if (isRaw) open == "/" && at("\\/") else source[position] == '\\'
                position = (position + if (isEscape) 2 else 1).coerceAtMost(source.length)
                parts += Node(Kind.WORD, source.substring(partStart, position), partStart until position)
            }
        }
        if (at(close)) position += close.length
        if (open.length == 3) skipWhile { it == open[0] }
        return Node(Kind.STRING, parts.joinToString("") { it.text }, start until position, parts)
    }

    private fun Node?.isOperand(): Boolean = this != null && kind != Kind.SYMBOL && text !in setOf("return", "in", "case", "else", "assert")

    private fun reference(): List<Node> = buildList {
        add(word())
        while (!kotlin && at(".") && source.getOrElse(position + 1) { ' ' }.isLetter()) {
            add(Node(Kind.SYMBOL, ".", position..position++))
            add(word())
        }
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
