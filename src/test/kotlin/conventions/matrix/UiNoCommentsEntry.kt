package conventions.matrix

import conventions.EslintInstall
import conventions.UiNoCommentsPluginTest
import conventions.harness.MatrixEntry
import conventions.harness.PluginUnderTest
import conventions.harness.Violation

class UiNoCommentsEntry : MatrixEntry {
    override val plugin by lazy {
        PluginUnderTest(
            "conventions.ui-no-comments",
            violation = Violation("// hidden", UiNoCommentsPluginTest.NOT_ALLOWED, "ui/src/App.ts"),
            alwaysRuns = UiNoCommentsPluginTest.ALWAYS_RUNS,
            configuration = "uiNoComments { directory = generateSequence(projectDir) { it.parentFile }" +
                ".map { it.resolve(\"ui\") }.first { it.exists() } }",
            files = EslintInstall.forwardingModules().mapKeys { "ui/${it.key}" } + ("ui/src/App.ts" to "export {};\n"),
        )
    }
}
