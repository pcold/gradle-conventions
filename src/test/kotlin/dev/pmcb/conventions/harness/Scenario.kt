package dev.pmcb.conventions.harness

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
    OWN_DETEKT_BASELINE_AND_HOOKS_PATH(ownDetekt = true, hooksDir = "team-hooks"),
    SUBPROJECT_BELOW_GIT_ROOT(
        gradleRoot = "services/backend",
        module = "app",
        sourceName = "Größe.kt",
        renamedFrom = "Before.kt",
        lineEnding = "\r\n",
        hooksDir = ".git/hooks",
    ),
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
    val dependencyScripts: List<String> = emptyList(),
) {
    init {
        optOuts.forEach { (scenario, reason) ->
            require(reason.isNotBlank()) { "$id opts out of $scenario without a reason." }
        }
    }

    val scenarios: List<Scenario> = Scenario.entries - optOuts.keys
}
