package conventions

internal class VersionLiterals(
    private val source: String,
    private val kotlin: Boolean,
    private val sharedVersions: Set<String>,
    catalogNames: Set<String>,
) {
    private val catalogs = catalogNames.toMutableSet()
    private val found = mutableListOf<String>()

    fun find(): List<String> {
        statements(ScriptParser(source, kotlin).nodes()).forEach { inspect(it, emptySet(), null) }
        return found
    }

    private fun statements(nodes: List<Node>): List<List<Node>> {
        val statements = mutableListOf(mutableListOf<Node>())
        nodes.forEachIndexed { index, node ->
            val (operand, previous) = (listOf(null, null) + statements.last()).takeLast(2)
            val next = nodes.subList(index, nodes.size).firstOrNull { !it.isSymbol("\n") }
            val infix = previous.isWord("version") && operand != null && operand.kind != Kind.SYMBOL
            val continues = infix || previous.isSymbol("+=,.:?(<&|") || next.isSymbol(".?")
            if (node.isSymbol(";") || (node.isSymbol("\n") && !continues)) statements += mutableListOf<Node>()
            if (!node.isSymbol("\n;")) statements.last() += node
        }
        return statements.filter { it.isNotEmpty() }
    }

    private fun inspect(nodes: List<Node>, scope: Set<String>, outer: IntRange?) {
        nodes.forEachIndexed { index, node ->
            val before = nodes.subList(0, index)
            val following = nodes.subList(index + 1, nodes.size)
            val here = scope + before.filter { it.kind == Kind.WORD }.map { it.text }
            val start = nodes.first().range.first
            if (node.isSymbol("=") && outer == null) assignCatalog(before, following)
            val version = when (node.kind) {
                Kind.WORD -> declaredVersion(node.text, before, following, here)
                Kind.BLOCK -> if ("dependencies" in here) positionalVersion(before.lastOrNull(), node) else null
                else -> null
            }
            val fromProperty = "plugins" in here || "eachPlugin" in here
            if (!version.isNullOrEmpty() && !isAllowed(version, fromProperty, shared.matches(firstText(nodes).orEmpty()))) {
                val call = listOf(following.firstOrNull(), node).firstOrNull { it.isBlock("(") }
                report(outer ?: start..(call ?: version.last()).range.last)
            }
            when {
                node.kind == Kind.STRING -> {
                    inspectCoordinate(node, following, here)
                    node.children.forEach { inspect(it.children, here, outer ?: node.range) }
                }
                node.isBlock("{") -> statements(node.children).forEach { inspect(it, here, null) }
                else -> inspect(node.children.filterNot { it.isSymbol("\n") }, here, outer ?: start..node.range.last)
            }
        }
    }

    private fun assignCatalog(before: List<Node>, value: List<Node>) {
        val name = before.takeWhile { !it.isSymbol(":") }.lastOrNull()
        if (name?.kind != Kind.WORD || value.firstOrNull().isSymbol("=")) return
        val generated = value.any { it.kind == Kind.WORD && it.text.startsWith("LibrariesFor") }
        if (generated || afterCatalog(value)?.isEmpty() == true) catalogs += name.text else catalogs -= name.text
    }

    private fun declaredVersion(name: String, before: List<Node>, following: List<Node>, scope: Set<String>): List<Node>? {
        val first = following.firstOrNull()
        val assigned = first.isSymbol("=") || (!kotlin && first.isSymbol(":"))
        val arguments = when {
            first.isBlock("(") -> arguments(first!!.children).map { if (it.getOrNull(1).isSymbol("=")) it.drop(2) else it }
            assigned && !following.getOrNull(1).isSymbol("=") -> arguments(following.drop(1)).take(1)
            first?.kind == Kind.STRING || first?.kind == Kind.WORD -> arguments(following.takeWhile { !it.isWord("apply") })
            else -> emptyList()
        }
        val scopes = if (assigned) setOf("dependencies") else setOf("dependencies", "versionCatalogs", "plugins")
        val isMap = assigned && (before + following).let { all -> all.any { it.isWord("group") } && all.any { it.isWord("name") } }
        return arguments.lastOrNull()?.takeIf {
            when (name) {
                in setters -> true
                "strictly", "require", "prefer" -> "version" in scope
                "version" -> ((assigned || before.isNotEmpty() || arguments.size > 1) && scopes.any { it in scope }) ||
                    (isMap && it.singleOrNull()?.kind == Kind.STRING)
                else -> false
            }
        }
    }

    private fun positionalVersion(callee: Node?, call: Node): List<Node>? {
        val name = callee?.text.orEmpty()
        val arguments = arguments(call.children)
        val version = arguments.getOrNull(if (name == "kotlin") 1 else 2) ?: return null
        val isCoordinate = arguments.take(2).all { it[0].kind == Kind.STRING && moduleText.matches(it[0].text) } && name != "files" &&
            !name.endsWith("Of", ignoreCase = true) && (version.first().kind != Kind.STRING || versionText.matches(version.first().text))
        return version.takeIf { !it.getOrNull(1).isSymbol("=:") && (name == "kotlin" || isCoordinate) }
    }

    private fun inspectCoordinate(string: Node, following: List<Node>, scope: Set<String>) {
        val joined = if (following.firstOrNull().isSymbol("+")) following.takeWhile { !it.isSymbol(",") } else emptyList()
        val operands = split(joined, "+").filter { it.isNotEmpty() }
        val parts = string.children + operands.flatMap { operand ->
            val only = operand.singleOrNull()
            if (only?.kind == Kind.STRING) only.children else listOf(Node(Kind.BLOCK, "$", operand.first().range, operand))
        }
        var segments = split(parts, ":")
        if (segments.size == 2 && "dependencies" in scope && segments[0].singleOrNull()?.kind == Kind.BLOCK) segments = listOf(segments[0]) + segments
        if (segments.size < 3) return
        val version = segments[2].takeWhile { it.text != "@" }
        val (group, name, text) = listOf(segments[0], segments[1], version).map { segment -> segment.joinToString("") { it.text } }
        if (!groupText.matches(group) || !moduleText.matches(name) || !versionText.matches(text)) return
        if (!isAllowed(listOf(Node(Kind.STRING, text, string.range, version)), false, shared.matches(group))) {
            report(string.range.first..(operands.lastOrNull()?.last() ?: string).range.last)
        }
    }

    private fun split(nodes: List<Node>, separator: String): List<List<Node>> {
        val parts = mutableListOf(mutableListOf<Node>())
        nodes.filterNot { it.isSymbol("\n") }.forEach {
            if (it.text == separator && it.kind != Kind.STRING) parts += mutableListOf<Node>() else parts.last() += it
        }
        return parts
    }

    private fun arguments(nodes: List<Node>): List<List<Node>> = split(nodes, ",").filter { it.isNotEmpty() }

    private fun isAllowed(value: List<Node>, fromProperty: Boolean, isShared: Boolean): Boolean {
        val only = value.singleOrNull()
        val inner = if (only?.kind == Kind.STRING) only.children.singleOrNull()?.takeIf { it.kind == Kind.BLOCK } else null
        return when {
            inner != null -> isAllowed(inner.children, fromProperty, isShared)
            only?.kind == Kind.STRING -> isShared && only.text in sharedVersions
            isShared || isRead(afterCatalog(value), "find") -> true
            else -> fromProperty && isRead(value.withoutOwner().takeIf { it.firstOrNull().isWord("providers") }?.drop(1), "gradleProperty")
        }
    }

    private fun afterCatalog(value: List<Node>): List<Node>? {
        val chain = value.withoutOwner()
        if (chain.firstOrNull()?.kind == Kind.WORD && chain.first().text in catalogs) return chain.drop(1)
        val lookup = value.indexOfFirst { it.isWord("named") || it.isWord("find") }.takeIf { it > 0 } ?: return null
        val name = value.getOrNull(lookup + 1)?.children?.singleOrNull()?.text
        val direct = value.take(lookup).all { it.kind == Kind.WORD || it.isSymbol(".<>") || (it.isBlock("(") && firstText(listOf(it)) == null) }
        return if (direct && name in catalogs) value.drop(lookup + 2) else null
    }

    private fun List<Node>.withoutOwner(): List<Node> =
        if (firstOrNull()?.text in setOf("project", "rootProject", "settings") && getOrNull(1).isSymbol(".")) drop(2) else this

    private fun isRead(chain: List<Node>?, lookup: String): Boolean =
        !chain.isNullOrEmpty() && chain.withIndex().all { (index, node) ->
            val previous = chain.getOrNull(index - 1)
            when (node.kind) {
                Kind.SYMBOL -> node.text == "."
                Kind.WORD -> previous.isSymbol(".")
                Kind.BLOCK -> node.text == "(" && (node.children.isEmpty() || previous?.text.orEmpty().startsWith(lookup))
                Kind.STRING -> false
            }
        }

    private fun firstText(nodes: List<Node>): String? =
        nodes.firstNotNullOfOrNull { if (it.kind == Kind.STRING) it.text else firstText(it.children) }

    private fun report(range: IntRange) {
        found += source.substring(range).replace(Regex("""\s+"""), " ")
    }

    private fun Node?.isSymbol(chars: String): Boolean = this?.kind == Kind.SYMBOL && text in chars

    private fun Node?.isWord(name: String): Boolean = this?.kind == Kind.WORD && text == name

    private fun Node?.isBlock(open: String): Boolean = this?.kind == Kind.BLOCK && text == open

    private companion object {
        val setters = setOf("useVersion", "useJUnit", "useJUnitJupiter", "useKotlinTest", "useSpock", "useTestNG")
        val shared = Regex("""(gradle-)?conventions|conventions\..*""")
        val groupText = Regex("""[A-Za-z_$][\w.$-]*""")
        val moduleText = Regex("""[\w.$-]*[A-Za-z_$][\w.$-]*""")
        val versionText = Regex("""[^\s/]*[\d$+%][^\s/]*|[\[(\]][^/]*\d[^/]*|latest\..*|(?i:latest|release)""")
    }
}
