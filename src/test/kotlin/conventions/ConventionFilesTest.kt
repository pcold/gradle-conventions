package conventions

import conventions.harness.ConsumerBuild
import conventions.harness.WarmTestKit
import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.deleteExisting
import kotlin.io.path.moveTo
import kotlin.io.path.readText
import kotlin.io.path.writeText

@ExtendWith(WarmTestKit::class)
class ConventionFilesTest {
    @BeforeEach
    fun resetProducer() {
        checkouts.git(producer, "checkout", "--force", "--detach", "0.1.0")
        checkouts.git(producer, "clean", "-fd")
    }

    @Test
    fun registersEveryDescriptor() {
        gradle().succeeds("pluginDescriptors")
        assertEquals(
            mapOf(
                "conventions.build-id" to "conventions.BuildIdPlugin",
                "conventions.claude-setup" to "conventions.ClaudeSetupPlugin",
                "conventions.diff-size" to "conventions.DiffSizePlugin",
                "conventions.frontend" to "conventions.FrontendPlugin",
                "conventions.kotlin-jvm" to "conventions.KotlinJvmPlugin",
                "conventions.kotlin-lint" to "conventions.KotlinLintPlugin",
                "conventions.migrations" to "conventions.MigrationsPlugin",
                "conventions.no-comments" to "conventions.NoCommentsPlugin",
                "conventions.placeholder" to "conventions.PlaceholderPlugin",
                "conventions.settings" to "conventions.SharedSettingsPlugin",
                "conventions.testing" to "conventions.TestingPlugin",
            ),
            registrations().filterKeys { it in existingIds },
        )

        addConvention("sample", "SamplePlugin")
        gradle().succeeds("pluginDescriptors")
        assertEquals("conventions.SamplePlugin", registrations()["conventions.sample"])
    }

    @Test
    fun checkRunsTheConventionFilesCheck() {
        val writesPom = "generatePomFileForLibraryPublication" to "Gradle never marks a task that writes a POM up to date."
        val result = gradle(alwaysCompiles + writesPom).succeeds("check", "-x", "test")
        assertEquals(TaskOutcome.SUCCESS, result.task(":checkConventionFiles")!!.outcome)
    }

    @Test
    fun failsForPluginClassWithoutDescriptor() {
        descriptor("placeholder").deleteExisting()
        gradle().succeeds("updateConventionIndex")
        failsCheck("conventions.PlaceholderPlugin has no descriptor in src/main/plugins.")
    }

    @Test
    fun failsForDescriptorWithoutPluginClass() {
        descriptor("placeholder").writeText("implementationClass=conventions.MissingPlugin\n")
        failsCheck("conventions.placeholder.properties names 'conventions.MissingPlugin', which is not a plugin class.")
        descriptor("placeholder").writeText("implementationClass=conventions.ConventionPlugin\n")
        failsCheck("conventions.placeholder.properties names 'conventions.ConventionPlugin', which is not a plugin class.")
    }

    @Test
    fun failsForDescriptorWithoutDoc() {
        doc("placeholder").deleteExisting()
        failsCheck("conventions.placeholder has no docs/conventions/conventions.placeholder.md.")
    }

    @Test
    fun failsForDocInSubdirectory() {
        val nested = producer.resolve("docs/conventions/nested").createDirectories()
        doc("placeholder").moveTo(nested.resolve("conventions.placeholder.md"))
        failsCheck("conventions.placeholder has no docs/conventions/conventions.placeholder.md.")
    }

    @Test
    fun failsForDocWithoutDescriptor() {
        doc("removed").writeText("## Why\n\n- It prevented a failure.\n- It removed a chore.\n")
        failsCheck("docs/conventions/conventions.removed.md has no descriptor in src/main/plugins.")
    }

    @Test
    fun failsForEveryDocThatDoesNotOpenWithWhy() {
        fun why(bullets: Int) = "## Why\n\n" + "- It prevents a failure.\n".repeat(bullets)
        val broken = mapOf(
            "application" to why(2) + "* It prevents a failure.\n".repeat(3),
            "build-id" to "",
            "claude-setup" to "Apply it.\n",
            "coverage" to why(1) + "\n- - -\n",
            "diff-coverage" to why(1) + "\n```\n- It is an example.\n```\n",
            "diff-size" to "## Usage\n\nApply it.\n\n${why(2)}",
            "frontend" to "Apply it.\n\n${why(2)}",
            "jooq" to why(1) + "\n ## Usage\n\n- Apply it in a module.\n",
            "kotlin-jvm" to "## Why\n",
            "kotlin-lint" to "## Why\n\n-\n-\n\n## Usage\n\n- Apply it.\n- Configure it.\n",
            "ktor" to why(2) + "\n### Details\n\n- It removes a chore.\n",
            "migrations" to why(1),
            "no-comments" to why(5),
            "npm-checks" to "## Why\n\n" + "* It prevents a failure.\n".repeat(3),
        )
        val markup = "- **Speed.** It is faster.\n- .editorconfig counts.\n- \"Stale\" output goes.\n- (Optional) tasks run.\n"
        val valid = mapOf(
            "placeholder" to "\uFEFF" + why(2),
            "settings" to "## Why\n\n$markup\n## Usage\n\n* Apply it.\n\n```\n- x\n```\n",
            "testing" to why(3).replace("\n", "\r\n"),
        )
        (broken + valid).forEach { (name, text) -> doc(name).writeText(text) }
        val problem = "must open with a '## Why' section of only 2 to 4 bullets, each one line that starts with '- ' and contains a letter."
        val output = gradle().failsOnce(problem, "checkConventionFiles").output
        val reported = Regex("docs/conventions/conventions\\.(\\S+)\\.md " + Regex.escape(problem)).findAll(output)
        assertEquals(broken.keys, reported.map { it.groupValues[1] }.toSet(), output)
    }

    @Test
    fun failsForStaleIndexUntilItIsUpdated() {
        addConvention("sample", "SamplePlugin")
        gradle().fails("The index in README.md is stale. Run ./gradlew updateConventionIndex.", "checkConventionFiles")
        gradle(alwaysCompiles).succeeds("updateConventionIndex", "checkConventionFiles")
        val entry = "- [`conventions.sample`](docs/conventions/conventions.sample.md)"
        assertTrue(entry in producer.resolve("README.md").readText().lines())
    }

    @Test
    fun failsForReadmeWithoutIndexMarkers() {
        producer.resolve("README.md").writeText("No index\n")
        failsCheck("README.md must contain <!-- conventions:begin --> before <!-- conventions:end -->.")
    }

    @Test
    fun branchesThatAddConventionsNextToEachOtherMerge() {
        val branches = mapOf("x-sample" to "XSamplePlugin", "y-sample" to "YSamplePlugin")
        branches.forEach { (name, type) ->
            checkouts.git(producer, "checkout", "-b", name, "0.1.0")
            addConvention(name, type)
            gradle().succeeds("updateConventionIndex")
            checkouts.git(producer, "add", "-A")
            checkouts.git(producer, "commit", "-m", name)
        }
        checkouts.git(producer, "merge", "--no-edit", "x-sample")
        gradle(alwaysCompiles).succeeds("checkConventionFiles")
    }

    private fun failsCheck(message: String) {
        gradle().failsOnce(message, "checkConventionFiles")
    }

    private fun gradle(alwaysRuns: Map<String, String> = emptyMap()) = ConsumerBuild(producer, alwaysRuns = alwaysRuns, buildCache = true)

    private fun addConvention(name: String, type: String) {
        descriptor(name).writeText("implementationClass=conventions.$type\n")
        doc(name).writeText("## Why\n\n- It prevents a failure.\n- It removes a chore.\n\n## Usage\n\nApply `conventions.$name`.\n")
        producer.resolve("src/main/kotlin/conventions/$type.kt").writeText(
            """
            package conventions

            import org.gradle.api.Project

            class $type : ConventionPlugin() {
                override fun applyConvention(project: Project) = Unit
            }
            """.trimIndent() + "\n",
        )
    }

    private fun descriptor(name: String): Path = producer.resolve("src/main/plugins/conventions.$name.properties")

    private fun doc(name: String): Path = producer.resolve("docs/conventions/conventions.$name.md")

    private fun registrations(): Map<String, String> =
        producer.resolve("build/pluginDescriptors").toFile().listFiles().orEmpty().associate { file ->
            file.nameWithoutExtension to file.readLines().single { it.startsWith("implementation-class=") }.substringAfter('=')
        }

    companion object {
        @TempDir
        @JvmStatic
        lateinit var tempDir: Path

        private lateinit var checkouts: ProducerCheckout
        private lateinit var producer: Path

        @BeforeAll
        @JvmStatic
        fun copyProducer() {
            checkouts = ProducerCheckout(tempDir)
            producer = checkouts.tagged("0.1.0")
        }

        private val alwaysCompiles = mapOf("checkKotlinCompilerVersion" to "The Kotlin plugin never marks it up to date.")

        private val existingIds = listOf(
            "build-id", "claude-setup", "diff-size", "frontend", "kotlin-jvm", "kotlin-lint",
            "migrations", "no-comments", "placeholder", "settings", "testing",
        ).map { "conventions.$it" }
    }
}
