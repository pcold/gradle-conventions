package conventions.matrix

import conventions.ClaudeSetupPluginTest
import conventions.harness.MatrixEntry
import conventions.harness.PluginUnderTest
import java.nio.file.Path
import kotlin.io.path.readText

class ClaudeSetupEntry : MatrixEntry {
    private val settings = Path.of(".claude/settings.json").readText()

    override val plugin = PluginUnderTest(
        "conventions.claude-setup",
        alwaysRuns = ClaudeSetupPluginTest.ALWAYS_RUNS,
        files = listOf("", "services/backend/").associate { "$it.claude/settings.json" to settings },
    )
}
