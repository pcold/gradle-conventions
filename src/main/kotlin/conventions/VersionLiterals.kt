package conventions

internal class VersionLiterals(
    private val source: String,
    private val kotlin: Boolean,
    private val sharedVersions: Set<String>,
    private val catalogNames: Set<String>,
) {
    private val assignments = mutableMapOf<String, List<Node>>()
    private val found = mutableListOf<IntRange>()

    fun find(): List<String> {
        val statements = statements(ScriptParser(source, kotlin).nodes())
        statements.forEach { collectAssignments(it, isStatement = true) }
        statements.forEach { inspect(it, emptyList(), null) }
        return found.map { source.substring(it).replace(Regex("""\s+"""), " ") }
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

    private fun collectAssignments(nodes: List<Node>, isStatement: Boolean) {
        nodes.forEachIndexed { index, node ->
            if (isStatement && (node.isSymbol("=") || node.isWord("by"))) assign(nodes.subList(0, index), nodes.subList(index + 1, nodes.size))
            if (node.isBlock("{")) {
                statements(node.children).forEach { collectAssignments(it, isStatement = true) }
            } else {
                collectAssignments(node.children, isStatement = false)
            }
        }
    }

    private fun inspect(nodes: List<Node>, scope: List<String>, outer: IntRange?) {
        nodes.forEachIndexed { index, node ->
            val before = nodes.subList(0, index)
            val following = nodes.subList(index + 1, nodes.size)
            val here = scope + before.filterIndexed { at, word -> word.kind == Kind.WORD && !readsDependencies(nodes, at) }.map { it.text }
            val start = nodes.first().range.first
            val leading = if (node.kind == Kind.STRING) leadingOperands(before) else emptyList()
            val callee = callee(
                if (node.isBlock("{")) before.dropLastWhile { it.isBlock("(") } else before.dropLast(leading.sumOf { it.size + 1 }),
            )
            val version = when (node.kind) {
                Kind.WORD, Kind.STRING -> declaredVersion(node, before, following, here)
                Kind.BLOCK -> if (node.text == "(" && "dependencies" in here) positionalVersion("$callee(", node) else null
                Kind.SYMBOL -> null
            }
            if (!version.isNullOrEmpty() && !isAllowed(version, here, shared.matches(firstText(nodes).orEmpty()))) {
                val call = listOf(following.firstOrNull(), node).firstOrNull { it.isBlock("(") }
                found += outer ?: start..(call ?: version.last()).range.last
            }
            val inner = here + (callee + if (node.kind == Kind.STRING) "(" else node.text)
            when {
                node.kind == Kind.STRING -> {
                    inspectCoordinate(node, leading, following, inner)
                    node.children.forEach { inspect(it.children, here, outer ?: node.range) }
                }
                node.isBlock("{") -> statements(node.children).forEach { inspect(it, inner, null) }
                else -> inspect(node.children.filterNot { it.isSymbol("\n") }, inner, outer ?: start..node.range.last)
            }
        }
    }

    private fun readsDependencies(nodes: List<Node>, index: Int): Boolean {
        val isMember = nodes[index].text == "dependencies" && nodes.getOrNull(index - 1).isSymbol(".") && nodes.getOrNull(index - 2)?.text !in owners
        val member = nodes.getOrNull(index + 2)?.text.orEmpty()
        return isMember && !nodes.getOrNull(index + 1).isBlock("{") && !handlerCalls.matches(member) && !configurations.matches("$member(")
    }

    private fun callee(before: List<Node>): String {
        val named = if (before.lastOrNull().isSymbol(">")) before.take(before.indexOfLast { it.isSymbol("<") }.coerceAtLeast(0)) else before
        return named.lastOrNull()?.takeIf { it.kind == Kind.WORD || it.kind == Kind.STRING }?.text.orEmpty()
    }

    private fun leadingOperands(before: List<Node>): List<List<Node>> {
        if (!before.lastOrNull().isSymbol("+")) return emptyList()
        val terms = before.dropLast(1)
        val joined = terms.zipWithNext().takeLastWhile { (left, right) ->
            left.isSymbol(".?!") || right.isSymbol(".?!") || (right.kind == Kind.BLOCK && left.kind != Kind.SYMBOL)
        }
        val operand = terms.takeLast(joined.size + 1).ifEmpty { return emptyList() }
        return leadingOperands(terms.dropLast(operand.size)) + listOf(operand)
    }

    private fun assign(before: List<Node>, value: List<Node>) {
        val target = before.takeWhile { !it.isSymbol(":") }
        val operator = target.takeLastWhile { it.isSymbol("+-?") }
        val name = target.dropLast(operator.size).lastOrNull()
        if (name?.kind != Kind.WORD || value.isEmpty() || value.first().isSymbol("=")) return
        assignments[name.text] = assignments[name.text].orEmpty() + Node(Kind.BLOCK, "(", value.first().range, operator + value)
    }

    private fun declaredVersion(name: Node, before: List<Node>, following: List<Node>, scope: List<String>): List<Node>? {
        val first = following.firstOrNull()
        val assigned = first.isSymbol("=") || (name.kind == Kind.STRING && first.isWord("to")) || (!kotlin && first.isSymbol(":"))
        val arguments = when {
            first.isBlock("(") -> arguments(first!!.children).map { if (it.getOrNull(1).isSymbol("=")) it.drop(2) else it }
            assigned && !following.getOrNull(1).isSymbol("=") -> arguments(following.drop(1)).take(1)
            name.kind == Kind.WORD && (first?.kind == Kind.STRING || (first?.kind == Kind.WORD && first.text !in operators)) ->
                arguments(following.takeWhile { !it.isWord("apply") })
            else -> emptyList()
        }
        val scopes = if (assigned) setOf("dependencies") else setOf("dependencies", "versionCatalogs", "plugins{")
        val isMap = assigned && !otherCalls.matches(innermostCall(scope)) && (before + following).map { it.text }.containsAll(listOf("group", "name"))
        return arguments.lastOrNull()?.takeIf {
            when (name.text) {
                in setters -> !assigned
                "strictly", "require", "prefer" -> "version{" in scope
                "version" -> (name.kind == Kind.WORD && (assigned || before.isNotEmpty() || arguments.size > 1) && scopes.any { it in scope }) ||
                    (isMap && (it.singleOrNull()?.kind == Kind.STRING || scope.any(dependencyScopes::contains)))
                else -> false
            }
        }
    }

    private fun positionalVersion(callee: String, call: Node): List<Node>? {
        val arguments = arguments(call.children)
        val version = arguments.getOrNull(if (pairs.matches(callee)) 1 else 2) ?: return null
        if (arguments.take(2).any { it[0].kind == Kind.STRING && ":" in it[0].text }) return null
        val coordinate = arguments.take(3).joinToString(":") { if (it[0].kind == Kind.STRING) it[0].text else "$" }
        val isDependency = when {
            pairs.matches(callee) -> !isPath(version, emptySet())
            kotlin && configurations.matches(callee) -> true
            callee == "add(" || version.any { it.isBlock("{") } -> false
            else -> positional.matches(coordinate) && !otherCalls.matches(callee) && !wrappers.matches(callee)
        }
        return version.takeIf { isDependency && !it.getOrNull(1).isSymbol("=:") }
    }

    private fun isPath(value: List<Node>, seen: Set<String>): Boolean {
        val first = value.firstOrNull() ?: return false
        if (first.isBlock("(")) return isPath(first.children + value.drop(1), seen)
        if (first.kind == Kind.STRING) return value.size == 1 && pathText.matches(first.text)
        val assigned = assignments[first.text]?.takeIf { value.size == 1 && first.text !in seen }
        return assigned?.all { isPath(listOf(it), seen + first.text) }
            ?: (value.none { it.kind == Kind.STRING } && pathWords.matches(value.lastOrNull { it.kind == Kind.WORD }?.text.orEmpty()))
    }

    private fun innermostCall(scope: List<String>): String = scope.lastOrNull { calls.matches(it) && !wrappers.matches(it) }.orEmpty()

    private fun inspectCoordinate(string: Node, leading: List<List<Node>>, following: List<Node>, scope: List<String>) {
        val joined = following.takeWhile { !it.isSymbol(",") }.takeIf { it.firstOrNull().isSymbol("+") }.orEmpty()
        val operands = leading + listOf(listOf(string)) + split(joined, "+").filter { it.isNotEmpty() }
        val parts = operands.flatMap { operand ->
            val only = operand.singleOrNull()
            if (only?.kind == Kind.STRING) only.children else listOf(Node(Kind.BLOCK, "$", operand.first().range, operand))
        }
        var segments = split(parts, ":")
        val call = innermostCall(scope)
        if (segments.size == 2 && (call == "dependencySet(" || isModule(segments[0], segments[1]))) segments = listOf(segments[0]) + segments
        if (segments.size < 3 || otherCalls.matches(call) || leading.any { it.singleOrNull()?.kind == Kind.STRING }) return
        val version = segments[2].takeWhile { it.text != "@" }
        val (group, name, text) = listOf(segments[0], segments[1], version).map { segment -> segment.joinToString("") { it.text } }
        val pattern = if (scope.any(dependencyScopes::contains)) declared else likely
        val value = listOf(Node(Kind.STRING, text, string.range, version))
        if (pattern.matches("$group:$name:$text") && !isAllowed(value, scope, shared.matches(group))) {
            found += operands.first().first().range.first..operands.last().last().range.last
        }
    }

    private fun isModule(first: List<Node>, second: List<Node>): Boolean {
        val code = first.singleOrNull()?.takeIf { it.kind == Kind.BLOCK }?.children ?: return false
        val assigned = code.singleOrNull()?.let { assignments[it.text] }.orEmpty().flatMap { it.children }
        return code.lastOrNull().isWord("module") || assigned.any { it.kind == Kind.STRING && ":" in it.text } ||
            second.firstOrNull()?.text.orEmpty().any { it.isDigit() } || second.singleOrNull()?.children.orEmpty().words().any(versionWord::containsMatchIn)
    }

    private fun split(nodes: List<Node>, separator: String): List<List<Node>> {
        val parts = mutableListOf(mutableListOf<Node>())
        nodes.filterNot { it.isSymbol("\n") }.forEach {
            if (it.text == separator && it.kind != Kind.STRING) parts += mutableListOf<Node>() else parts.last() += it
        }
        return parts
    }

    private fun arguments(nodes: List<Node>): List<List<Node>> = split(nodes, ",").filter { it.isNotEmpty() }

    private fun isAllowed(value: List<Node>, scope: List<String>, isShared: Boolean): Boolean {
        val text = value.singleOrNull()?.takeIf { it.kind == Kind.STRING }
            ?: return isShared || isRead(value, "plugins{" in scope || "eachPlugin{" in scope, false, emptySet())
        val code = text.children.singleOrNull()?.takeIf { it.kind == Kind.BLOCK } ?: return isShared && text.text in sharedVersions
        return isAllowed(code.children, scope, isShared)
    }

    private fun isRead(value: List<Node>, isPlugin: Boolean, isTyped: Boolean, seen: Set<String>): Boolean {
        val types = value.flatMapIndexed { index, node ->
            if (node.isBlock("(") && (index == 0 || value[index - 1].text.endsWith("ByType"))) node.children else listOf(node)
        }
        val isCatalog = isTyped || types.any { it.kind == Kind.WORD && (it.text in catalogTypes || it.text.startsWith("LibrariesFor")) }
        val uncast = value.withoutCast()
        val first = uncast.firstOrNull() ?: return false
        if (first.isBlock("(")) return isRead(first.children.withoutCast().ifEmpty { return false } + uncast.drop(1), isPlugin, isCatalog, seen)
        val chain = if (first.text in owners && uncast.getOrNull(1).isSymbol(".")) uncast.drop(2) else uncast
        val head = chain.firstOrNull()?.text.orEmpty()
        assignments[head]?.takeIf { head !in seen }?.let { values -> return values.all { isRead(listOf(it) + chain.drop(1), isPlugin, isCatalog, seen + head) } }
        val isProperty = isPlugin && (chain.singleOrNull()?.text in owners || (head == "providers" && chain.any { it.isWord("gradleProperty") }))
        return (isCatalog || isProperty || head in catalogNames) && chain.withIndex().all { (index, node) ->
            val previous = chain.getOrNull(index - 1)
            when (node.kind) {
                Kind.SYMBOL -> node.text in ".?!<>"
                Kind.WORD -> previous == null || previous.kind == Kind.SYMBOL
                Kind.BLOCK -> node.text == "(" && (node.children.isEmpty() || previous?.text.orEmpty().let { it in lookups || it.startsWith("find") })
                Kind.STRING -> false
            }
        }
    }

    private fun List<Node>.withoutCast(): List<Node> {
        val cast = dropWhile { !it.isWord("as") }
        return if (cast.all { it.kind == Kind.WORD || it.isSymbol(".?<>") }) take(size - cast.size) else emptyList()
    }

    private fun List<Node>.words(): List<String> = flatMap { if (it.kind == Kind.WORD) listOf(it.text) else it.children.words() }

    private fun firstText(nodes: List<Node>): String? =
        nodes.firstNotNullOfOrNull { if (it.kind == Kind.STRING) it.text else firstText(it.children) }

    private fun Node?.isSymbol(chars: String): Boolean = this?.kind == Kind.SYMBOL && text in chars

    private fun Node?.isWord(name: String): Boolean = this?.kind == Kind.WORD && text == name

    private fun Node?.isBlock(open: String): Boolean = this?.kind == Kind.BLOCK && text == open

    private companion object {
        val setters = setOf("useVersion", "useJUnit", "useJUnitJupiter", "useKotlinTest", "useSpock", "useTestNG")
        val operators = setOf("in", "is", "as", "instanceof", "else", "to", "and", "or")
        val shared = Regex("""(gradle-)?conventions|conventions\..*""")
        val calls = Regex(""".*[({\[]""")
        val wrappers = Regex("""(|to|return|\w*Of)\(|.*\[""")
        val otherCalls = Regex(
            """(project|files?|uri|because|print(ln)?|lifecycle|quiet|error|warn|info|debug|expand|attributes|properties|belongsTo|\w*[cC]apabilit(y|ies))\(""",
        )
        val configurations = Regex("""(api|classpath|kapt\w*|ksp\w*|implementation|\w+(Implementation|Api|Only|OnlyApi|Processor))\(""")
        val handlerCalls = Regex("""add|create|constraints|components|modules|platform|enforcedPlatform""")
        val versionWord = Regex("""((^|[^a-zA-Z])version|Version|VERSION)s?(?![a-z])""")
        val pathText = Regex("""(file|link):.*""")
        val pathWords = Regex("""file|resolve|dir|as\w*File|\w*(File|Dir|Directory)""")
        val pairs = Regex("""(kotlin|npm|\w+Npm)\(""")
        val dependencyScopes = setOf("dependencies", "versionCatalogs", "resolutionStrategy", "dependencyManagement")
        val owners = setOf("project", "rootProject", "settings")
        val catalogTypes = setOf("versionCatalogs", "VersionCatalogsExtension", "requested")
        val lookups = setOf("named", "getByType", "getByName", "gradleProperty")
        const val NAME = """[\w.$-]*[A-Za-z_$][\w.$-]*"""
        val declared = Regex("""[A-Za-z_$][\w.$-]*:$NAME:([^\s/]+|[\[(\]][^/]*)""")
        val positional = Regex("""[\w-]+(\.[\w-]+)+:$NAME:.+|[\w-]+:$NAME:[\d\[(].*|\$:$NAME:\d\S*""")
        val likely = Regex(
            """[A-Za-z][\w-]*(\.[\w-]+)+:[\w.$-]*[A-Za-z][\w.$-]*:([^\s/]*([\d$+%]|(?i:latest|release|snapshot|final))[^\s/]*|[\[(\]][^/]*\d[^/]*)|""" +
                """([A-Za-z][\w-]*):\4[\w.-]*:\d[^\s/]*""",
        )
    }
}
