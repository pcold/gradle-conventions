package dev.pmcb.conventions

import dev.pmcb.conventions.harness.ConsumerBuild
import dev.pmcb.conventions.harness.WarmTestKit
import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.readText
import kotlin.io.path.writeText

@ExtendWith(WarmTestKit::class)
class ClaudeSetupPluginTest {
    @TempDir
    lateinit var projectDir: Path

    private val marketplace = """"cursor-plugins": { "source": { "source": "github", "repo": "cursor/plugins" } }"""
    private val marketplaceKey = """"extraKnownMarketplaces": { $marketplace }"""
    private val pstackKey = """"enabledPlugins": { "pstack@cursor-plugins": true }"""

    @BeforeEach
    fun writeProject() {
        projectDir.resolve("settings.gradle.kts").writeText("rootProject.name = \"sample\"\n")
        buildScript("")
    }

    @Test
    fun settingsOfThisRepositoryPassAndReuseTheConfigurationCache() {
        settings(Path.of(System.getProperty("user.dir"), ".claude/settings.json").readText())
        val result = consumer().succeeds("check")
        assertEquals(TaskOutcome.SUCCESS, result.task(":checkClaudeSetup")!!.outcome)
        settings("{ $marketplaceKey }")
        assertTrue(fail(pstackKey).contains("Configuration cache entry reused."))
    }

    @Test
    fun missingFileFailsAndNamesEveryKey() {
        val output = fail(".claude/settings.json does not exist.")
        assertTrue(output.contains(marketplaceKey))
        assertTrue(output.contains(pstackKey))
    }

    @Test
    fun invalidJsonFails() {
        val valid = "{ $marketplaceKey, $pstackKey }"
        listOf("{", valid.replace("true }", "true, }"), "$valid x", "$valid }", "// comment\n$valid").forEach { text ->
            settings(text)
            fail(".claude/settings.json is not valid JSON: ")
        }
        listOf("", "[]").forEach { text ->
            settings(text)
            fail(".claude/settings.json must contain a JSON object.")
        }
    }

    @Test
    fun missingOrDisabledPluginFailsAndNamesTheKey() {
        listOf(
            "",
            """, "enabledPlugins": {}""",
            """, "enabledPlugins": []""",
            """, "enabledPlugins": { "pstack": true }""",
            """, "enabledPlugins": { "pstack@cursor-plugins": false }""",
            """, "enabledPlugins": { "pstack@cursor-plugins": "true" }""",
        ).forEach { plugins ->
            settings("{ $marketplaceKey$plugins }")
            val output = fail(pstackKey)
            assertFalse(output.contains(marketplaceKey), plugins)
        }
    }

    @Test
    fun missingOrDifferentMarketplaceFailsAndNamesTheKey() {
        listOf(
            "",
            """"extraKnownMarketplaces": {}, """,
            "${marketplaceKey.replace("cursor/plugins", "example/plugins")}, ",
            "${marketplaceKey.replace("\"cursor-plugins\"", "\"plugins\"")}, ",
        ).forEach { marketplaces ->
            settings("{ $marketplaces$pstackKey }")
            val output = fail(marketplaceKey)
            assertFalse(output.contains(pstackKey), marketplaces)
        }
    }

    @Test
    fun requiredPluginsAreConfigurable() {
        settings("{ $marketplaceKey }")
        buildScript("claudeSetup { requiredPlugins.add(\"other@example\") }")
        val added = fail(pstackKey)
        assertTrue(added.contains(""""enabledPlugins": { "other@example": true }"""))
        buildScript("claudeSetup { requiredPlugins.set(listOf(\"other@example\")) }")
        val replaced = fail(""""enabledPlugins": { "other@example": true }""")
        assertFalse(replaced.contains(pstackKey))
    }

    private fun buildScript(configuration: String) {
        projectDir.resolve("build.gradle.kts").writeText("plugins { id(\"dev.pmcb.conventions.claude-setup\") }\n$configuration\n")
    }

    private fun settings(text: String) {
        projectDir.resolve(".claude").createDirectories().resolve("settings.json").writeText(text)
    }

    private fun fail(message: String): String = consumer().fails(message, "check").output

    private fun consumer() = ConsumerBuild(projectDir, injectPlugins = true, alwaysRuns = ALWAYS_RUNS)

    companion object {
        val ALWAYS_RUNS = mapOf(
            "checkClaudeSetup" to "It has no outputs.",
            "check" to "It depends on checkClaudeSetup, which always runs.",
        )
    }
}
