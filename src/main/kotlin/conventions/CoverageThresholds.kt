package conventions

import java.math.BigDecimal

internal object CoverageThresholds {
    private val metrics = listOf("lines", "functions", "branches", "statements")
    private val full = BigDecimal(100)
    private val brackets = mapOf("{" to "}", "(" to ")", "[" to "]")
    private val regex = Regex("""/(?![*/])(?:[^\\/\[\n]|\\.|\[(?:[^]\\\n]|\\.)*])+/\w*""")
    private val token = Regex(
        """\s+|//[^\n]*|/\*[\s\S]*?\*/|"[^"\\\n]*+(?:\\[\s\S][^"\\\n]*+)*+"|'[^'\\\n]*+(?:\\[\s\S][^'\\\n]*+)*+'|""" +
            """`[^`\\]*+(?:\\[\s\S][^`\\]*+)*+`|\.\.\.|=>|\.?\d[\w.]*|[\p{L}_$][\p{L}\w$]*|[\s\S]""",
    )
    private val factories = setOf("defineConfig", "mergeConfig")
    private val exports = setOf("default", "exports", "return")
    private val branches = setOf("if", "switch", "try")
    private val declarations = setOf("const", "let", "var") + branches

    fun read(source: String): Map<String, BigDecimal> {
        val objects = scope(parse(source).children).filter { (node) -> entries(node).any { it.key == "test" } }
        val thresholds = objects
            .mapNotNull { (node, exported) -> find(node, "test")?.takeIf { exported || literal(it) != null } }
            .mapNotNull { inside(it, "coverage") }
            .mapNotNull { inside(it, "thresholds") }
        if (thresholds.size > 1) throw UnreadableThresholds("test.coverage.thresholds is set more than once")
        val value = thresholds.firstOrNull() ?: return emptyMap()
        val replaced = objects.any { (node, exported) ->
            exported && entries(node).any { it.key == null } && find(node, "test")?.let { inside(it, "coverage") }?.let { inside(it, "thresholds") } == null
        }
        val node = literal(value)?.takeUnless { replaced }
            ?: throw UnreadableThresholds("test, coverage and thresholds must be object literals, written together and after any spread")
        return limits(node, null)
    }

    private fun scope(file: List<Node>): List<Pair<Node, Boolean>> {
        val (declared, exported) = file.indexOfFirst { it.text in exports }.let { if (it < 0) file to emptyList() else file.take(it) to file.drop(it) }
        val names = names(exported)
        val cuts = listOf(0) + declared.indices.filter { declared[it].text in declarations } + declared.size
        return cuts.zipWithNext().flatMap { (from, to) ->
            declared.subList(from, to).let { objects(it, it.firstOrNull()?.text in branches || it.getOrNull(1)?.text in names) }
        } + objects(exported, true)
    }

    private fun objects(nodes: List<Node>, exported: Boolean): List<Pair<Node, Boolean>> =
        nodes.flatMapIndexed { index, node ->
            val inner = exported || nodes.getOrNull(index - 1)?.text in factories
            when (node.text) {
                "{" -> listOf(node to inner) + if (inner && node.children.any { it.text == "return" }) scope(node.children) else entries(node).filterNot { it.property }.flatMap { objects(it.value, inner) }
                "(", "[" -> objects(node.children, inner)
                else -> emptyList()
            }
        }

    private fun names(nodes: List<Node>): Set<String> =
        nodes.flatMap { if (it.text == "{") emptySet() else names(it.children) + it.text }.toSet()

    private fun limits(node: Node, glob: String?): Map<String, BigDecimal> {
        val prefix = glob?.let { "'$it' " }.orEmpty()
        val values = entries(node).associate { (key, value) ->
            (key ?: throw UnreadableThresholds("${prefix}thresholds contain a spread or a computed key")) to value
        }
        val own = values.filterKeys { it in metrics }.mapValues { (name, value) ->
            value.joinToString("") { it.text }.replace("_", "").toBigDecimalOrNull()
                ?: throw UnreadableThresholds("$prefix$name is not a number literal")
        }
        val shorthand = if (flag(values, "100", prefix)) metrics.associateWith { full } else emptyMap()
        val perFile = if (flag(values, "perFile", prefix)) mapOf("perFile" to BigDecimal.ONE) else emptyMap()
        val limits = (own + shorthand + perFile).mapKeys { prefix + it.key }
        if (glob != null) return limits
        return (values - metrics - setOf("100", "perFile", "autoUpdate")).entries.fold(limits) { all, (name, value) ->
            all + limits(literal(value) ?: throw UnreadableThresholds("'$name' is not an object literal"), name)
        }
    }

    private fun flag(values: Map<String, List<Node>>, name: String, prefix: String): Boolean {
        val value = values[name] ?: return false
        return value.joinToString("") { it.text }.toBooleanStrictOrNull()
            ?: throw UnreadableThresholds("$prefix$name is not true or false")
    }

    private fun inside(value: List<Node>, key: String): List<Node>? {
        val node = literal(value) ?: return emptyList()
        return find(node, key)
    }

    private fun find(node: Node, key: String): List<Node>? {
        val last = entries(node).lastOrNull { it.key == key || it.key == null } ?: return null
        return if (last.key == null) emptyList() else last.value
    }

    private fun literal(value: List<Node>): Node? =
        value.firstOrNull()?.takeIf { it.text == "{" && (value.size == 1 || value[1].text in setOf("as", "satisfies")) }

    private fun entries(node: Node): List<Entry> {
        val parts = node.children.fold(listOf(emptyList<Node>())) { parts, next ->
            if (next.text == ",") parts + listOf(emptyList()) else parts.dropLast(1) + listOf(parts.last() + next)
        }
        return parts.filter { it.isNotEmpty() }.map { part ->
            val first = part.first().text
            when {
                first == "..." || first == "[" -> Entry(null, part)
                part.getOrNull(1)?.text == ":" -> Entry(first.removeSurrounding("'").removeSurrounding("\""), part.drop(2), true)
                else -> Entry(first, part)
            }
        }
    }

    private fun parse(source: String): Node {
        val open = ArrayDeque(listOf(Node("")))
        var position = 0
        while (position < source.length) {
            val siblings = open.last().children
            val text = (regex.matchAt(source, position).takeUnless { endsOperand(siblings.lastOrNull()) } ?: token.matchAt(source, position)!!).value
            position += text.length
            when {
                text.isBlank() || text.startsWith("//") || text.startsWith("/*") -> Unit
                text in brackets -> Node(text).let {
                    siblings += it
                    open.addLast(it)
                }
                text in brackets.values ->
                    if (brackets[open.removeLast().text] != text) throw UnreadableThresholds("the brackets do not match")
                text in setOf("'", "\"", "`") -> throw UnreadableThresholds("a string is not closed")
                else -> siblings += Node(text)
            }
        }
        if (open.size > 1) throw UnreadableThresholds("a bracket is not closed")
        return open.single()
    }

    private fun endsOperand(node: Node?): Boolean =
        node != null && node.text != "return" && (node.text in brackets || node.text.last().let { it.isLetterOrDigit() || it in "_$'\"`" })

    private class Node(val text: String, val children: MutableList<Node> = mutableListOf())

    private data class Entry(val key: String?, val value: List<Node>, val property: Boolean = false)
}

internal class UnreadableThresholds(reason: String) : Exception(reason)
