package conventions

import org.gradle.testkit.runner.GradleRunner
import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.readText
import kotlin.io.path.writeText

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
        val result = runner("check", "--configuration-cache").build()
        assertEquals(TaskOutcome.SUCCESS, result.task(":checkClaudeSetup")!!.outcome)
        settings("{ $marketplaceKey }")
        val broken = runner("check", "--configuration-cache").buildAndFail()
        assertTrue(broken.output.contains("Configuration cache entry reused."))
        assertTrue(broken.output.contains(pstackKey))
    }

    @Test
    fun missingFileFailsAndNamesEveryKey() {
        val output = fail()
        assertTrue(output.contains(".claude/settings.json does not exist."))
        assertTrue(output.contains(marketplaceKey))
        assertTrue(output.contains(pstackKey))
    }

    @Test
    fun invalidJsonFails() {
        val valid = "{ $marketplaceKey, $pstackKey }"
        listOf("{", valid.replace("true }", "true, }"), "$valid x", "$valid }", "// comment\n$valid").forEach { text ->
            settings(text)
            assertTrue(fail().contains(".claude/settings.json is not valid JSON: "), text)
        }
        listOf("", "[]").forEach { text ->
            settings(text)
            assertTrue(fail().contains(".claude/settings.json must contain a JSON object."), text)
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
            val output = fail()
            assertTrue(output.contains(pstackKey), plugins)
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
            val output = fail()
            assertTrue(output.contains(marketplaceKey), marketplaces)
            assertFalse(output.contains(pstackKey), marketplaces)
        }
    }

    @Test
    fun requiredPluginsAreConfigurable() {
        settings("{ $marketplaceKey }")
        buildScript("claudeSetup { requiredPlugins.add(\"other@example\") }")
        val added = fail()
        assertTrue(added.contains(pstackKey))
        assertTrue(added.contains(""""enabledPlugins": { "other@example": true }"""))
        buildScript("claudeSetup { requiredPlugins.set(listOf(\"other@example\")) }")
        val replaced = fail()
        assertFalse(replaced.contains(pstackKey))
        assertTrue(replaced.contains(""""enabledPlugins": { "other@example": true }"""))
    }

    private fun buildScript(configuration: String) {
        projectDir.resolve("build.gradle.kts").writeText("plugins { id(\"conventions.claude-setup\") }\n$configuration\n")
    }

    private fun settings(text: String) {
        projectDir.resolve(".claude").createDirectories().resolve("settings.json").writeText(text)
    }

    private fun fail(): String = runner("check").buildAndFail().output

    private fun runner(vararg args: String): GradleRunner =
        GradleRunner.create()
            .withProjectDir(projectDir.toFile())
            .withPluginClasspath()
            .withArguments(*args)
}
