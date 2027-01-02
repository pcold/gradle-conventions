package dev.pmcb.conventions.rules

private val qualifiedName = Regex("""[^\s.<>()]+(\.[^\s.<>()]+)+""")

internal fun qualifiedNames(rule: String, option: String, required: String, additional: List<String>): Set<String> {
    require(required.isNotBlank()) { "$rule is active, but its required option `$option` is not set. Set it to a fully qualified name." }
    return (listOf(required) + additional).onEach {
        require(it.matches(qualifiedName)) { "$rule needs fully qualified names in `$option` and `${option}s`, not `$it`." }
    }.toSet()
}
