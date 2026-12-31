package conventions

internal class VersionLiterals(private val source: String, private val kotlin: Boolean, private val sharedVersions: Set<String>) {
    fun find(): List<String> =
        find(ScriptParser(source, kotlin).nodes()).map { source.substring(it).replace(Regex("""\s+"""), " ") }

    private fun find(nodes: List<Node>, inDependencies: Boolean = false): List<IntRange> = nodes.flatMapIndexed { index, node ->
        val following = nodes.subList(index + 1, nodes.size)
        val own = when {
            node.kind == Kind.WORD && node.text in pluginCalls -> listOfNotNull(pluginVersion(node, statement(following)))
            inDependencies && node.kind != Kind.BLOCK && dependencyCalls.matches(node.text) -> dependencyVersions(node, following)
            else -> emptyList()
        }
        own + find(node.children, inDependencies || nodes.getOrNull(index - 1).isWord("dependencies"))
    }

    private fun pluginVersion(call: Node, statement: List<Node>): IntRange? {
        val id = statement.firstOrNull()?.takeIf { it.kind == Kind.STRING || it.isBlock("(") } ?: return null
        val following = statement.dropWhile { !it.isWord("version") }.drop(1)
        val argument = following.firstOrNull() ?: return null
        val next = following.getOrNull(1)
        val isWhole = next == null || next.text == "apply" || next.isSymbol(",") || (argument.isBlock("(") && next.isSymbol("."))
        val version = if (argument.isBlock("(")) arguments(argument.children).singleOrNull()?.singleOrNull() else argument
        val owner = if (id.kind == Kind.STRING) id else id.children.firstOrNull { it.kind == Kind.STRING }
        return (call.range.first..argument.range.last).takeIf { isWhole && isTyped(version) && !isShared(owner?.text, version?.text) }
    }

    private fun dependencyVersions(call: Node, following: List<Node>): List<IntRange> {
        val first = following.firstOrNull() ?: return emptyList()
        val isCommand = !kotlin && call.kind == Kind.WORD && (first.kind == Kind.STRING || first.kind == Kind.WORD)
        val arguments = if (first.isBlock("(")) arguments(first.children) else if (isCommand) arguments(statement(following)) else emptyList()
        val last = if (first.isBlock("(")) first else arguments.lastOrNull()?.last() ?: return emptyList()
        val owner = arguments.firstOrNull { it.isNamed("group") } ?: arguments.firstOrNull()?.takeIf { it.size == 1 }
        return arguments.mapIndexedNotNull { index, argument ->
            val value = argument.last()
            val isPositional = kotlin && index == 2 && argument.size == 1 && ':' !in value.text
            val match = coordinate.matchEntire(value.text)?.takeIf { argument.size == 1 && value.kind == Kind.STRING }
            when {
                match != null -> value.range.takeUnless { isShared(match.groupValues[1], match.groupValues[2]) }
                (argument.isNamed("version") || isPositional) && isTyped(value) && !isShared(owner?.last()?.text, value.text) ->
                    call.range.first..last.range.last
                else -> null
            }
        }
    }

    private fun statement(nodes: List<Node>): List<Node> {
        val end = nodes.indices.firstOrNull { nodes[it].isSymbol(";") || (nodes[it].isSymbol("\n") && !continues(nodes, it)) }
        return nodes.take(end ?: nodes.size).filterNot { it.isSymbol("\n") }
    }

    private fun continues(nodes: List<Node>, newline: Int): Boolean {
        val previous = nodes.getOrNull(newline - 1)
        val next = nodes.drop(newline).firstOrNull { !it.isSymbol("\n") }
        return previous.isSymbol(",.\n") || previous.isWord("version") || next.isSymbol(".")
    }

    private fun arguments(nodes: List<Node>): List<List<Node>> {
        val arguments = mutableListOf(mutableListOf<Node>())
        nodes.filterNot { it.isSymbol("\n") }.forEach { if (it.isSymbol(",")) arguments += mutableListOf<Node>() else arguments.last() += it }
        return arguments.filter { it.isNotEmpty() }
    }

    private fun isTyped(version: Node?): Boolean = version?.kind == Kind.STRING && version.text.isNotBlank() && '$' !in version.text

    private fun isShared(owner: String?, version: String?): Boolean = owner != null && shared.matches(owner) && version in sharedVersions

    private fun List<Node>.isNamed(name: String): Boolean = size == 3 && first().text == name && this[1].isSymbol("=:")

    private fun Node?.isSymbol(chars: String): Boolean = this?.kind == Kind.SYMBOL && text in chars

    private fun Node?.isWord(word: String): Boolean = this?.kind == Kind.WORD && text == word

    private fun Node?.isBlock(open: String): Boolean = this?.kind == Kind.BLOCK && text == open

    private companion object {
        val pluginCalls = setOf("id", "kotlin", "alias")
        val dependencyCalls =
            Regex("""api|implementation|classpath|(kapt|ksp)\w*|platform|enforcedPlatform|\w+(Api|Implementation|Only|Processor|Plugins)""")
        val coordinate = Regex("""([^:/\s]+):[^:/\s]+:([^:@$]+)([:@].*)?""")
        val shared = Regex("""(gradle-)?conventions|conventions\..*""")
    }
}
