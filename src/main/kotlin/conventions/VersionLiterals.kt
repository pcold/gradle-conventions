package conventions

internal object VersionLiterals {
    private const val INTERPOLATION = """\$\{[^}\n]*\}"""
    private const val TEXT = """["'](?:[^"'\n$]++|$INTERPOLATION|\$)*+["']"""
    private const val VERSION = """["']((?:[^"'\n$]++|$INTERPOLATION|\$)++)["']"""
    private const val VERSION_ARGUMENT = """(?:\(\s*$VERSION\s*\)|$VERSION)"""
    private const val RANGE = """[\[(\]][^"'\n:/@]*[\])\[]"""
    private const val MODULE_VERSION = """((?:$RANGE)?+(?:[^"'\s:/@$]++|$INTERPOLATION|\$)*+)"""
    private const val ARGUMENTS = """\((?:[^()]++|\([^()]*+\))*+\)"""
    private const val CONFIGURATION = """\b\w*(?:[iI]mplementation|[aA]pi|[oO]nly|[cC]lasspath|[pP]rocessor|Plugins|ksp|kapt)"""

    private val patterns = listOf(
        """["'][A-Za-z_$][\w.$\{}-]*:[\w.$\{}-]*[A-Za-z_][\w.$\{}-]*:(?=[^"'\s:/@]*[\d$+]|latest\.|[\[(\]][^"'\n:/@]*\d)$MODULE_VERSION(?=[:@"'])[^"'\n]*["']""",
        """\b\w++\s*+(?:$ARGUMENTS|$TEXT)(?:[ \t]*|\s*\.\s*)version\b\s*$VERSION_ARGUMENT""",
        """\bkotlin\s*\(\s*(?:module\s*=\s*)?$TEXT\s*,\s*(?:version\s*=\s*)?$VERSION\s*\)""",
        """\bversion\s*\(\s*$TEXT\s*,\s*$VERSION\s*\)""",
        """\bversion\s*(?:\(\s*$TEXT\s*\)\s*)?\{[^{}]*\b(?:strictly|require|prefer)\s*$VERSION_ARGUMENT[^{}]*\}?""",
        """\buseVersion\s*$VERSION_ARGUMENT""",
        """\bgroup\s*[:=]\s*$TEXT\s*,\s*name\s*[:=]\s*$TEXT\s*,\s*version\s*[:=]\s*$VERSION""",
        """$CONFIGURATION["']?\s*\(\s*$TEXT\s*,\s*$TEXT\s*,\s*(?:version\s*=\s*)?$VERSION[^()]*\)""",
    ).map(::Regex)

    private val stringOrComment =
        Regex("\"\"\"[\\s\\S]*?\"\"\"|\"(?:[^\"\\\\\\n]++|\\\\.)*+\"|'(?:[^'\\\\\\n]++|\\\\.)*+'|//[^\\n]*|/\\*[\\s\\S]*?\\*/")
    private val catalogVersion = Regex("""\$\{(?:\w+(?:\([^()]*\))?\.)+(?:versions\.|findVersion\()[^}]*\}""")
    private val interpolated = Regex("""\$\w+|$INTERPOLATION""")
    private val owner = Regex("""["']([^"':]+)""")
    private val whitespace = Regex("""\s+""")

    fun find(script: String, sharedVersions: Set<String>): List<String> {
        val code = stringOrComment.replace(script) { if (it.value.startsWith("/")) " " else it.value }
        return patterns.flatMap { it.findAll(code) }
            .filterNot { match ->
                val version = match.groups.drop(1).firstNotNullOf { it }.value
                catalogVersion.matches(version) ||
                    (isShared(match.value) && (version in sharedVersions || interpolated.matches(version)))
            }
            .map { it.value.replace(whitespace, " ").trim() }
    }

    private fun isShared(literal: String): Boolean {
        val name = owner.find(literal)?.groupValues?.get(1).orEmpty()
        return name == "conventions" || name == "gradle-conventions" || name.startsWith("conventions.")
    }
}
