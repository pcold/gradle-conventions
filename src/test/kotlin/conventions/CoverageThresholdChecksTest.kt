package conventions

import org.gradle.testkit.runner.BuildResult
import org.gradle.testkit.runner.GradleRunner
import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.deleteExisting
import kotlin.io.path.moveTo
import kotlin.io.path.readText
import kotlin.io.path.writeText

class CoverageThresholdChecksTest {
    @TempDir
    lateinit var tempDir: Path

    private val repository get() = tempDir.resolve("repository")

    @BeforeEach
    fun writeRepository() {
        repository.createDirectories()
        write(".gitignore", ".gradle/\nbuild/\n")
        write(
            "settings.gradle.kts",
            """
            pluginManagement { repositories { gradlePluginPortal() } }
            plugins { id("conventions.settings") }
            rootProject.name = "sample"
            """.trimIndent(),
        )
        configure()
        git("init", "-b", "main")
        git("config", "user.name", "dev")
        git("config", "user.email", "dev@example.com")
    }

    @Test
    fun initialUnchangedAndRaisedThresholdsPassAndReuseTheConfigurationCache() {
        write(CONFIG, "export default {};\n")
        land()
        write(CONFIG, thresholds("lines: 80, 'src/**': { branches: 70 }"))
        val initial = runner("check", "--configuration-cache").build()
        assertEquals(TaskOutcome.SUCCESS, initial.task(":checkCoverageThresholds")!!.outcome)
        land()
        val unchanged = runner("check", "--configuration-cache").build()
        assertTrue(unchanged.output.contains("Configuration cache entry reused."), unchanged.output)
        write(CONFIG, thresholds("lines: 80.5, functions: 10, 'src/**': { branches: 71 }"))
        runner("check", "--configuration-cache").build()
        write(CONFIG, thresholds("lines: 79, 'src/**': { branches: 70 }"))
        val lowered = runner("check", "--configuration-cache").buildAndFail()
        assertTrue(lowered.output.contains("Configuration cache entry reused."), lowered.output)
        assertMessage(lowered, "ui/vite.config.ts: lines was lowered from 80 to 79.")
    }

    @Test
    fun loweredAndRemovedMetricsFail() {
        write(CONFIG, thresholds("perFile: true, lines: 80, branches: -10, functions: -10, statements: -5, 'src/**': { lines: 90, branches: 70 }"))
        land()
        write(CONFIG, thresholds("lines: 80, branches: -11, functions: 100, statements: 0, 'src/**': { lines: 89.9 }"))
        commit("lower")
        val result = fail()
        assertMessage(result, "ui/vite.config.ts: perFile was removed; it was true.")
        assertMessage(result, "ui/vite.config.ts: branches was lowered from -10 to -11.")
        assertMessage(result, "ui/vite.config.ts: statements was lowered from -5 to 0.")
        assertMessage(result, "ui/vite.config.ts: 'src/**' lines was lowered from 90 to 89.9.")
        assertMessage(result, "ui/vite.config.ts: 'src/**' branches was removed; it was 70.")
        assertFalse(result.output.contains("functions was"), result.output)
    }

    @Test
    fun removedAndUnreadableThresholdsFail() {
        write(CONFIG, thresholds("lines: 80"))
        land()
        write(CONFIG, "export default { test: { coverage: {} }, other: { thresholds: { lines: 80 } } };\n")
        assertMessage(fail(), "ui/vite.config.ts: lines was removed; it was 80.")
        write(CONFIG, thresholds("lines: minimum"))
        assertMessage(fail(), "vite.config.ts: lines is not a number literal.")
        file(CONFIG).deleteExisting()
        assertMessage(fail(), "ui/vite.config.ts: lines was removed; it was 80.")
    }

    @Test
    fun comparesWithTheMergeBaseOfTheConfiguredRef() {
        write(CONFIG, thresholds("lines: 80"))
        land()
        git("checkout", "main")
        write(CONFIG, thresholds("lines: 90"))
        commit("raise")
        git("checkout", "work")
        runner("check").build()
        git("merge", "main")
        write(CONFIG, thresholds("lines: 85"))
        assertMessage(fail(), "lines was lowered from 90 to 85.")
        configure(baseRef = "origin/missing")
        assertMessage(fail(), "cannot find the merge base with 'origin/missing'.")
    }

    @Test
    fun unreadableLandedThresholdsCanBeReplaced() {
        write(CONFIG, thresholds("lines: minimum"))
        land()
        write(CONFIG, thresholds("lines: 80"))
        assertMessage(runner("check").build(), "Not comparing with the coverage thresholds in ui/vite.config.ts")
    }

    @Test
    fun movedConfigurationIsComparedWithThePreviousLocation() {
        write(CONFIG, thresholds("lines: 80"))
        land()
        file("web").createDirectories()
        file(CONFIG).moveTo(file("web/vite.config.ts"))
        configure("directory = file(\"web\")")
        assertMessage(fail(), "ui/vite.config.ts has landed with coverage thresholds that are no longer checked.")
        val previous = "directory = file(\"web\"); previousCoverageConfigFile = file(\"ui/vite.config.ts\")"
        configure(previous)
        runner("check").build()
        write("web/vite.config.ts", thresholds("lines: 70"))
        assertMessage(fail(), "web/vite.config.ts: lines was lowered from 80 to 70.")
        write("web/vite.config.ts", thresholds("lines: 80"))
        land()
        runner("check").build()
        write("web/vite.config.ts", thresholds("lines: 70"))
        assertMessage(fail(), "web/vite.config.ts: lines was lowered from 80 to 70.")
        configure("coverageConfigFile = file(\"web/vitest.config.ts\"); previousCoverageConfigFile = file(\"old/vite.config.ts\")")
        write("web/vitest.config.ts", thresholds("lines: 70"))
        assertMessage(fail(), "Neither web/vitest.config.ts nor the previous coverage configuration old/vite.config.ts exists")
    }

    @Test
    fun separateAndAdditionalConfigurationsAreChecked() {
        write(CONFIG, thresholds("lines: 80"))
        land()
        write(CONFIG, "export default {};\n")
        write("ui/vitest.config.ts", thresholds("lines: 80"))
        write("ui/unit.config.ts", thresholds("lines: 60"))
        assertMessage(fail(), "vitest.config.ts instead of")
        configure("coverageConfigFile = directory.file(\"vitest.config.ts\")")
        assertMessage(fail(), "ui/vite.config.ts has landed with coverage thresholds that are no longer checked.")
        val main = "coverageConfigFile = directory.file(\"vitest.config.ts\"); previousCoverageConfigFile = directory.file(\"vite.config.ts\")"
        val unit = "coverageConfigs.register(\"unit\") { configFile = directory.file(\"unit.config.ts\") }"
        configure("$main\n$unit")
        val result = runner("check", "--configuration-cache").build()
        assertEquals(TaskOutcome.SUCCESS, result.task(":checkUnitCoverageThresholds")!!.outcome)
        land()
        write("ui/unit.config.ts", thresholds("lines: 50"))
        assertMessage(fail(), "ui/unit.config.ts: lines was lowered from 60 to 50.")
        file("ui/unit.config.ts").moveTo(file("ui/renamed.ts"))
        assertMessage(fail(), "unit.config.ts does not exist.")
        configure("$main\n" + unit.replace("unit.config.ts", "renamed.ts"))
        assertMessage(fail(), "ui/unit.config.ts has landed with coverage thresholds that are no longer checked.")
        configure(main)
        assertMessage(fail(), "ui/unit.config.ts has landed with coverage thresholds that are no longer checked.")
    }

    @Test
    fun replacedConfigurationFailsWhenTheOldOrNewFileAlreadyExists() {
        val vitest = "coverageConfigFile = directory.file(\"vitest.config.ts\")"
        configure(vitest)
        write(CONFIG, "export default {};\n")
        write("ui/vitest.config.ts", thresholds("lines: 80"))
        land()
        file("ui/vitest.config.ts").deleteExisting()
        configure()
        write(CONFIG, thresholds("lines: 10"))
        assertMessage(fail(), "ui/vitest.config.ts has landed with coverage thresholds that are no longer checked.")
        configure("previousCoverageConfigFile = directory.file(\"vitest.config.ts\")")
        assertMessage(fail(), "ui/vite.config.ts: lines was lowered from 80 to 10.")
        write(CONFIG, thresholds("lines: 80"))
        land()
        configure(vitest)
        write("ui/vitest.config.ts", thresholds("lines: 10"))
        assertMessage(fail(), "ui/vite.config.ts has landed with coverage thresholds that are no longer checked.")
    }

    @Test
    fun configurationThatVitestPrefersFails() {
        configure("coverageConfigFile = directory.file(\"vite.config.mts\")")
        write("ui/vite.config.mts", thresholds("lines: 80"))
        land()
        runner("check").build()
        write("ui/vitest.config.ts", "export default {};\n")
        assertMessage(fail(), "vitest.config.ts instead of")
        file("ui/vitest.config.ts").moveTo(file(CONFIG))
        assertMessage(fail(), "vite.config.ts instead of")
        file(CONFIG).moveTo(file("ui/vite.config.js"))
        runner("check").build()
    }

    @Test
    fun configurationsOfNestedModulesBelongToThem() {
        write("settings.gradle.kts", file("settings.gradle.kts").readText() + "\ninclude(\"admin\")\n")
        write("admin/build.gradle.kts", file("build.gradle.kts").readText())
        write("admin/ui/vite.config.ts", thresholds("lines: 60"))
        write(CONFIG, thresholds("lines: 80"))
        land()
        runner("check", "--configuration-cache").build()
        write("admin/ui/vite.config.ts", thresholds("lines: 50"))
        assertMessage(fail(), "admin/ui/vite.config.ts: lines was lowered from 60 to 50.")
    }

    @Test
    fun moveInOneModuleDoesNotFailAnotherWithoutThresholds() {
        write("settings.gradle.kts", file("settings.gradle.kts").readText() + "\ninclude(\"first\", \"second\")\n")
        val build = file("build.gradle.kts").readText()
        write("build.gradle.kts", "")
        write("first/build.gradle.kts", build)
        write("second/build.gradle.kts", build)
        write("second/ui/vite.config.ts", thresholds("lines: 80"))
        land()
        file("second/web").createDirectories()
        file("second/ui/vite.config.ts").moveTo(file("second/web/vite.config.ts"))
        write("second/build.gradle.kts", build + "frontend { directory = file(\"web\") }\n")
        assertMessage(fail(), "second/ui/vite.config.ts has landed with coverage thresholds that are no longer checked.")
        val previous = "frontend { directory = file(\"web\"); previousCoverageConfigFile = file(\"ui/vite.config.ts\") }\n"
        write("second/build.gradle.kts", build + previous)
        runner("check", "--configuration-cache").build()
    }

    @Test
    fun registeringBothFilesDoesNotLowerWhatVitestEnforces() {
        write(CONFIG, thresholds("lines: 80"))
        land()
        write("ui/vitest.config.ts", thresholds("lines: 10"))
        configure("coverageConfigs.register(\"unit\") { configFile = directory.file(\"vitest.config.ts\") }")
        assertMessage(fail(), "ui/vitest.config.ts: lines was lowered from 80 to 10.")
        val swapped = "coverageConfigs.register(\"unit\") { configFile = directory.file(\"vite.config.ts\") }"
        configure("coverageConfigFile = directory.file(\"vitest.config.ts\")\n$swapped")
        assertMessage(fail(), "ui/vitest.config.ts: lines was lowered from 80 to 10.")
        write("ui/vitest.config.ts", thresholds("lines: 80"))
        runner("check").build()
    }

    @Test
    fun deletedConfigurationsCanBeDropped() {
        write("settings.gradle.kts", file("settings.gradle.kts").readText() + "\ninclude(\"other\")\n")
        write("other/build.gradle.kts", file("build.gradle.kts").readText())
        write("other/ui/vite.config.ts", thresholds("lines: 80"))
        write("ui/e2e.config.ts", thresholds("lines: 90"))
        configure("coverageConfigs.register(\"e2e\") { configFile = directory.file(\"e2e.config.ts\") }")
        land()
        val removed = "removedCoverageConfigFiles.from(\"ui/e2e.config.ts\")"
        configure(removed)
        assertMessage(runner(":checkCoverageThresholds").buildAndFail(), "e2e.config.ts still exists.")
        file("ui/e2e.config.ts").deleteExisting()
        runner("check", "--configuration-cache").build()
        configure()
        assertMessage(fail(), "ui/e2e.config.ts has landed with coverage thresholds that are no longer checked.")
        git("checkout", "--", "ui/e2e.config.ts")
        git("rm", "-r", "-q", "ui/e2e.config.ts")
        configure(removed)
        land()
        configure()
        runner("check").build()
    }

    @Test
    fun deletedMainConfigurationCanBeDropped() {
        write(CONFIG, thresholds("lines: 80"))
        land()
        file(CONFIG).deleteExisting()
        assertMessage(fail(), "ui/vite.config.ts: lines was removed; it was 80.")
        configure("removedCoverageConfigFiles.from(\"ui/vite.config.ts\")")
        runner("check").build()
    }

    @Test
    fun renamedMainConfigurationIsNotComparedWithALowerPriorityFile() {
        val vite = "coverageConfigs.register(\"other\") { configFile = directory.file(\"vite.config.ts\") }"
        configure("coverageConfigFile = directory.file(\"vitest.config.ts\")\n$vite")
        write("ui/vitest.config.ts", thresholds("lines: 80"))
        write(CONFIG, thresholds("lines: 90"))
        land()
        file("ui/vitest.config.ts").moveTo(file("ui/vitest.config.mts"))
        val previous = "previousCoverageConfigFile = directory.file(\"vitest.config.ts\")"
        configure("coverageConfigFile = directory.file(\"vitest.config.mts\")\n$previous\n$vite")
        runner("check").build()
    }

    @Test
    fun renamedModuleCannotDropItsThresholds() {
        val settings = file("settings.gradle.kts").readText()
        val build = file("build.gradle.kts").readText()
        write("settings.gradle.kts", settings + "\ninclude(\"first\")\n")
        write("build.gradle.kts", "")
        write("first/build.gradle.kts", build)
        write("first/ui/vite.config.ts", thresholds("lines: 80"))
        land()
        write("settings.gradle.kts", settings + "\ninclude(\"second\")\n")
        git("mv", "first", "second")
        write("second/ui/vite.config.ts", "export default {};\n")
        assertMessage(fail(), "first/ui/vite.config.ts has landed with coverage thresholds that are no longer checked.")
    }

    @Test
    fun deletedModuleDoesNotFailAnotherWithoutThresholds() {
        val settings = file("settings.gradle.kts").readText()
        val build = file("build.gradle.kts").readText()
        write("settings.gradle.kts", settings + "\ninclude(\"first\", \"second\")\n")
        write("build.gradle.kts", "")
        write("first/build.gradle.kts", build)
        write("second/build.gradle.kts", build)
        write("second/ui/vite.config.ts", thresholds("lines: 80"))
        land()
        write("settings.gradle.kts", settings + "\ninclude(\"first\")\n")
        git("rm", "-r", "-q", "second")
        runner("check").build()
    }

    @Test
    fun missingRepositoryFailsOnlyWithThresholds() {
        Files.move(file(".git"), tempDir.resolve("moved"))
        runner("check").build()
        write(CONFIG, thresholds("lines: 80"))
        assertMessage(fail(), "The coverage threshold check requires a git repository.")
    }

    private fun configure(settings: String = "", baseRef: String = "main") = write(
        "build.gradle.kts",
        "plugins { id(\"conventions.frontend\") }\nfrontend {\ncoverageBaseRef = \"$baseRef\"\n$settings\n}\n",
    )

    private fun thresholds(values: String): String =
        "export default defineConfig({ test: { coverage: { thresholds: { $values } } } });\n"

    private fun assertMessage(result: BuildResult, message: String) = assertTrue(result.output.contains(message), result.output)

    private fun fail(): BuildResult = runner("check").buildAndFail()

    private fun runner(vararg args: String): GradleRunner =
        GradleRunner.create().withProjectDir(repository.toFile()).withPluginClasspath().withArguments(*args)

    private fun file(path: String): Path = repository.resolve(path)

    private fun write(path: String, text: String) {
        file(path).apply { parent.createDirectories() }.writeText(text)
    }

    private fun land() {
        commit("land")
        git("checkout", "-B", "main")
        git("checkout", "-B", "work")
    }

    private fun commit(message: String) {
        git("add", "-A")
        git("commit", "-m", message)
    }

    private fun git(vararg args: String) = ProducerCheckout(tempDir).git(repository, *args)

    private companion object {
        const val CONFIG = "ui/vite.config.ts"
    }
}
