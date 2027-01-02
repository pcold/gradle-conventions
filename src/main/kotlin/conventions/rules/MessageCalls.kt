package conventions.rules

private const val LOGGER = "io.github.oshai.kotlinlogging.KLogger"
private val contractChecks = setOf("kotlin.require", "kotlin.check", "kotlin.requireNotNull", "kotlin.checkNotNull")
private val logCalls = listOf("trace", "debug", "info", "warn", "error").map { "$LOGGER.$it" }.toSet()
private val messageCall = Regex("""((?:[^\s.<>()*=]+\.)+(?:[^\s.<>()*=]+\*?|\*))=(\d{1,2})""")

internal class MessageCalls(additional: List<String>) {
    private val mapped = additional.map { entry ->
        val match = requireNotNull(messageCall.matchEntire(entry)) {
            "UnsafeMessageInterpolation needs entries such as `sample.Failures.reject=0` or `sample.Failures.new*=0` " +
                "in `additionalMessageCalls`, not `$entry`."
        }
        match.groupValues[1] to match.groupValues[2].toInt()
    }

    fun messageIndexes(callable: String, parameterCount: Int): Set<Int> {
        val shared = when (callable) {
            "kotlin.error" -> 0
            in contractChecks -> 1
            in logCalls -> parameterCount - 1
            else -> null
        }
        return mapped.filter { (name, _) -> matches(name, callable) }.map { it.second }.toSet() + setOfNotNull(shared)
    }

    private fun matches(name: String, callable: String): Boolean =
        if (name.endsWith('*')) callable.startsWith(name.dropLast(1)) else callable == name
}
