package dev.pmcb.conventions.matrix

import dev.pmcb.conventions.EslintInstall
import dev.pmcb.conventions.UiNoCommentsPluginTest
import dev.pmcb.conventions.harness.MatrixEntry
import dev.pmcb.conventions.harness.PluginUnderTest
import dev.pmcb.conventions.harness.Violation

class UiNoCommentsEntry : MatrixEntry {
    override val plugin by lazy {
        PluginUnderTest(
            "dev.pmcb.conventions.ui-no-comments",
            violation = Violation("// hidden", UiNoCommentsPluginTest.NOT_ALLOWED, "ui/src/App.ts"),
            alwaysRuns = UiNoCommentsPluginTest.ALWAYS_RUNS,
            configuration = "uiNoComments { directory = generateSequence(projectDir) { it.parentFile }" +
                ".map { it.resolve(\"ui\") }.first { it.exists() } }",
            files = EslintInstall.forwardingModules().mapKeys { "ui/${it.key}" } + ("ui/src/App.ts" to "export {};\n"),
        )
    }
}
