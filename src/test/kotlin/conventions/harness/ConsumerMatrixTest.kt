package conventions.harness

import conventions.ClaudeSetupPluginTest
import conventions.DiffSizePluginTest
import conventions.KotlinJvmPluginTest
import conventions.MigrationsPluginTest
import conventions.ProducerCheckout
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestFactory
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.nameWithoutExtension
import kotlin.io.path.readText

class ConsumerMatrixTest {
    @TempDir
    lateinit var tempDir: Path

    private val pluginCheckout by lazy { ProducerCheckout(tempDir).pinned(tempDir) }

    private val plugins = listOf(
        PluginUnderTest("conventions.placeholder"),
        PluginUnderTest(
            "conventions.no-comments",
            violation = Violation("// hidden", "NoComments: comment is not allowed."),
        ),
        PluginUnderTest(
            "conventions.diff-size",
            violation = Violation(List(401) { "val n$it = $it" }.joinToString("\n"), "over the cap of 400"),
            alwaysRuns = DiffSizePluginTest.ALWAYS_RUNS,
            writes = setOf(".githooks/pre-push", ".git/config"),
        ),
        PluginUnderTest(
            "conventions.kotlin-jvm",
            violation = Violation(
                "context(value: String) fun greeting(): String = value",
                "The feature \"context parameters\"",
            ),
            alwaysRuns = KotlinJvmPluginTest.ALWAYS_RUNS,
        ),
        PluginUnderTest(
            "conventions.kotlin-lint",
            violation = Violation("class  Spaced", "Unnecessary long whitespace"),
            alwaysRuns = mapOf("checkEditorConfig" to "It reads .editorconfig files that Gradle does not track."),
            configuration = "kotlinLint { detektConfig.from(\"detekt.yml\") }",
            moduleFiles = mapOf("detekt.yml" to "style:\n  FunctionOnlyReturningConstant:\n    active: false\n"),
            requiredPlugins = mapOf("dev.detekt" to "detekt", "org.jlleitschuh.gradle.ktlint" to "ktlint"),
        ),
        PluginUnderTest(
            "conventions.testing",
            violation = Violation("class Broken", "SampleSpec found a broken class"),
            moduleFiles = mapOf("src/test/kotlin/SampleSpec.kt" to SAMPLE_SPEC),
        ),
        PluginUnderTest("conventions.build-id", tasks = listOf("jar", "check")),
        PluginUnderTest("conventions.frontend"),
        PluginUnderTest(
            "conventions.migrations",
            violation = Violation("select 2;", "V1__first.sql has landed and was edited", "db/migration/V1__first.sql"),
            alwaysRuns = MigrationsPluginTest.ALWAYS_RUNS,
            configuration = "migrations { register(\"main\") { directory.set(\"db/migration\") } }",
            files = mapOf("db/migration/V1__first.sql" to "select 1;\n"),
        ),
        PluginUnderTest(
            "conventions.jooq",
            violation = Violation("val table: Int = sample.jooq.tables.references.WIDGET", "actual 'Widget'"),
            configuration = JOOQ_CONFIGURATION,
            moduleFiles = mapOf("db/migration/V1__widget.sql" to "create table widget (id int primary key);\n"),
        ),
        PluginUnderTest("conventions.settings", appliesToSettings = true),
        PluginUnderTest(
            "conventions.claude-setup",
            alwaysRuns = ClaudeSetupPluginTest.ALWAYS_RUNS,
            files = listOf("", "services/backend/").associate {
                "$it.claude/settings.json" to Path.of(".claude/settings.json").readText()
            },
        ),
    )

    @Test
    fun everyRegisteredPluginIsInTheMatrix() {
        val registered = Files.list(Path.of("build/pluginDescriptors")).use { paths ->
            paths.map { it.nameWithoutExtension }.toList()
        }
        assertEquals(registered.toSet(), plugins.map { it.id }.toSet())
    }

    @Test
    fun optOutNeedsAReason() {
        assertThrows(IllegalArgumentException::class.java) {
            PluginUnderTest("sample", optOuts = mapOf(Scenario.SINGLE_PROJECT to " "))
        }
        val plugin = PluginUnderTest("sample", optOuts = mapOf(Scenario.SINGLE_PROJECT to "reason"))
        assertEquals(Scenario.entries - Scenario.SINGLE_PROJECT, plugin.scenarios)
    }

    @TestFactory
    fun everyPluginWorksInEveryScenario(): List<DynamicTest> = plugins.flatMap { plugin ->
        plugin.scenarios.map { scenario ->
            DynamicTest.dynamicTest("${plugin.id} $scenario") { verify(plugin, scenario) }
        }
    }

    @Test
    fun configurationWritesAboveTheGradleRootAreRejected() {
        val placeholder = PluginUnderTest("conventions.placeholder")
        val scenario = Scenario.GRADLE_ROOT_BELOW_GIT_ROOT
        val consumer = Consumer(pluginCheckout, tempDir.resolve("writes-above-root"), placeholder, scenario)
        consumer.appendToBuildScript("rootDir.resolve(\"../../.git/config\").appendText(\"\\n\")")
        val error = assertThrows(AssertionError::class.java) { consumer.build.succeeds("check") }
        assertTrue(error.message!!.contains("Configuration changed files: [.git/config]"), error.message)
    }

    @Test
    fun diffSizeEntryFailsWhenCheckNoLongerInstallsHooks() {
        val diffSize = plugins.single { it.id == "conventions.diff-size" }
        val unwired = diffSize.copy(configuration = "tasks.check { setDependsOn(listOf(\"diffSize\")) }")
        val error = assertThrows(AssertionError::class.java) { verify(unwired, Scenario.SINGLE_PROJECT) }
        assertTrue(error.message!!.contains("Tasks declared as always running were not in the build: [installGitHooks]"), error.message)
    }

    private fun verify(plugin: PluginUnderTest, scenario: Scenario) {
        val consumer = Consumer(pluginCheckout, tempDir.resolve("${plugin.id}-$scenario"), plugin, scenario)
        val before = consumer.trackedFiles()
        consumer.build.succeeds(*plugin.tasks.toTypedArray())
        val changed = ConsumerBuild.changedFiles(before, consumer.trackedFiles())
        assertEquals(emptySet<String>(), changed - allowedWrites(plugin, scenario, before))
        plugin.violation?.let {
            consumer.append(it.line, it.file)
            consumer.build.fails(it.message, *plugin.tasks.toTypedArray(), "--continue")
        }
    }

    private fun allowedWrites(plugin: PluginUnderTest, scenario: Scenario, before: Set<String>): Set<String> =
        if (scenario.hooksDir == null) plugin.writes else plugin.writes - ConsumerBuild.fileNames(before)

    private companion object {
        val JOOQ_CONFIGURATION = """
            dependencies { implementation(conventions.bundles.jooq) }
            jooqConventions {
                migrationsDirectory = layout.projectDirectory.dir("db/migration")
                schemaName = "sample"
                packageName = "sample.jooq"
            }
        """.trimIndent()
        val SAMPLE_SPEC = """
            import io.kotest.core.spec.style.FunSpec

            class SampleSpec : FunSpec({
                test("no broken class") {
                    check(javaClass.getResource("/Broken.class") == null) { "SampleSpec found a broken class" }
                }
            })
        """.trimIndent() + "\n"
    }
}
