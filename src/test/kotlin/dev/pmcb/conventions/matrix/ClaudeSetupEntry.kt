package dev.pmcb.conventions.matrix

import dev.pmcb.conventions.ClaudeSetupPluginTest
import dev.pmcb.conventions.harness.MatrixEntry
import dev.pmcb.conventions.harness.PluginUnderTest
import java.nio.file.Path
import kotlin.io.path.readText

class ClaudeSetupEntry : MatrixEntry {
    private val settings = Path.of(".claude/settings.json").readText()

    override val plugin = PluginUnderTest(
        "dev.pmcb.conventions.claude-setup",
        alwaysRuns = ClaudeSetupPluginTest.ALWAYS_RUNS,
        files = listOf("", "services/backend/").associate { "$it.claude/settings.json" to settings },
    )
}
