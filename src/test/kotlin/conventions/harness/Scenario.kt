package conventions.harness

enum class Scenario(
    val gradleRoot: String = "",
    val module: String = "",
    val sourceName: String = "Sample.kt",
    val renamedFrom: String? = null,
    val lineEnding: String = "\n",
    val ownDetekt: Boolean = false,
    val hooksDir: String? = null,
) {
    SINGLE_PROJECT,
    PLUGIN_ON_SUBPROJECT(module = "app"),
    GRADLE_ROOT_BELOW_GIT_ROOT(gradleRoot = "services/backend"),
    DETEKT_WITH_OWN_BASELINE(ownDetekt = true),
    EXISTING_GIT_HOOKS(hooksDir = ".git/hooks"),
    CUSTOM_HOOKS_PATH(hooksDir = "team-hooks"),
    RENAMED_NON_ASCII_CRLF_FILE(sourceName = "Größe.kt", renamedFrom = "Before.kt", lineEnding = "\r\n"),
}

data class Violation(val line: String, val message: String, val file: String? = null)

data class PluginUnderTest(
    val id: String,
    val violation: Violation? = null,
    val optOuts: Map<Scenario, String> = emptyMap(),
    val alwaysRuns: Map<String, String> = emptyMap(),
    val writes: Set<String> = emptySet(),
    val appliesToSettings: Boolean = false,
    val tasks: List<String> = listOf("check"),
    val configuration: String = "",
    val files: Map<String, String> = emptyMap(),
    val moduleFiles: Map<String, String> = emptyMap(),
    val requiredPlugins: Map<String, String> = emptyMap(),
    val toleratedDeprecations: Map<String, String> = emptyMap(),
) {
    init {
        optOuts.forEach { (scenario, reason) ->
            require(reason.isNotBlank()) { "$id opts out of $scenario without a reason." }
        }
    }

    val scenarios: List<Scenario> = Scenario.entries - optOuts.keys
}
