package conventions.matrix

import conventions.harness.MatrixEntry
import conventions.harness.PluginUnderTest
import conventions.harness.Violation

class KotlinLintEntry : MatrixEntry {
    override val plugin = PluginUnderTest(
        "conventions.kotlin-lint",
        violation = Violation("class  Spaced", "Unnecessary long whitespace"),
        alwaysRuns = mapOf("checkEditorConfig" to "It reads .editorconfig files that Gradle does not track."),
        configuration = "kotlinLint { detektConfig.from(\"detekt.yml\") }",
        moduleFiles = mapOf("detekt.yml" to "style:\n  FunctionOnlyReturningConstant:\n    active: false\n"),
        requiredPlugins = mapOf("dev.detekt" to "detekt", "org.jlleitschuh.gradle.ktlint" to "ktlint"),
    )
}
