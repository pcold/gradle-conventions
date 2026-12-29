package conventions

import org.gradle.testkit.runner.GradleRunner
import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.deleteExisting
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.io.path.writeText

class VersionLiteralsPluginTest {
    @TempDir
    lateinit var tempDir: Path

    private val projectDir: Path by lazy { tempDir.resolve("consumer").createDirectories() }
    private val checkouts by lazy { ProducerCheckout(tempDir) }
    private val coordinate = "\"com.example:lib:1.0\""

    @BeforeEach
    fun writeProject() {
        write(".gitignore", ".gradle/\nbuild/\n")
        write("settings.gradle.kts", "include(\"app\")\n")
        write("build.gradle.kts", plugin())
        write("app/build.gradle.kts", app(0))
        checkouts.git(projectDir, "init", "-b", "main")
        checkouts.git(projectDir, "config", "user.name", "dev")
        checkouts.git(projectDir, "config", "user.email", "dev@example.com")
        commit()
        checkouts.git(projectDir, "checkout", "-b", "work")
    }

    @Test
    fun passesCatalogDeclarationsAndSharedPinWithConfigurationCache() {
        val checkout = checkouts.clone(checkouts.tagged("0.1.0"), "0.1.0", tempDir.resolve("gradle-conventions"))
        write("gradle.properties", "conventions.version=0.1.0\nresolver.version=1.0.0\n")
        write(
            "settings.gradle.kts",
            """
            pluginManagement {
                includeBuild("$checkout")
                repositories { gradlePluginPortal() }
                plugins {
                    id("org.gradle.toolchains.foojay-resolver-convention") version providers.gradleProperty("resolver.version").get()
                }
            }
            plugins {
                id("conventions.settings") version "0.1.0"
                id("org.gradle.toolchains.foojay-resolver-convention")
            }
            """.trimIndent() + "\n",
        )
        write(
            "build.gradle.kts",
            """
            plugins {
                alias(conventions.plugins.kotlin.jvm)
                id("conventions.version-literals")
            }
            versionLiterals { baseRef = "main" }
            dependencies {
                implementation(conventions.jooq)
                implementation("org.jooq:jooq:${'$'}{conventions.versions.jooq.get()}")
            }
            """.trimIndent() + "\n",
        )
        stage()
        val runner = GradleRunner.create()
            .withProjectDir(projectDir.toFile())
            .withArguments("versionLiterals", "--configuration-cache")
        assertEquals(TaskOutcome.SUCCESS, runner.build().task(":versionLiterals")!!.outcome)
        val reused = runner.build()
        assertEquals(TaskOutcome.SUCCESS, reused.task(":versionLiterals")!!.outcome)
        assertTrue(reused.output.contains("Configuration cache entry reused."), reused.output)
    }

    @Test
    fun allowsASharedPinReadFromAnyProperty() {
        write("gradle.properties", "tooling.pin=7.7.7\n")
        write("other/build.gradle.kts", "plugins { id(\"conventions.placeholder\") version \"7.7.7\" }\n")
        assertFails("other/build.gradle.kts:id(\"conventions.placeholder\") version \"7.7.7\" is a version literal")
        write("build.gradle.kts", plugin("sharedVersion = providers.gradleProperty(\"tooling.pin\")"))
        assertPasses()
    }

    @Test
    fun allowsOnlyKnownCatalogs() {
        val version = "\"com.example:lib:${'$'}{tools.versions.lib.get()}\""
        write("other/build.gradle.kts", "dependencies { implementation($version) }\n")
        assertFails("other/build.gradle.kts:$version is a version literal")
        write("build.gradle.kts", plugin("catalogNames.add(\"tools\")"))
        assertPasses()
    }

    @Test
    fun failsOnInlineVersionsInEveryKindOfScript() {
        val pluginVersion = "id(\"com.example.tool\") version \"1.0\""
        val evaluated = listOf("settings.gradle.kts", "build.gradle.kts", "app/build.gradle.kts", "buildSrc/build.gradle.kts")
        val declared = listOf("nested/lib/build.gradle", "build-logic/settings.gradle", "build-logic/src/main/kotlin/shared.gradle.kts")
        evaluated.forEach { path ->
            val file = projectDir.resolve(path)
            write(path, (if (file.exists()) file.readText() else "") + "val tool = $coordinate\n")
        }
        declared.forEach { write(it, "plugins { $pluginVersion }\ndependencies { implementation($coordinate) }\n") }
        val output = assertFails()
        (evaluated + declared).forEach { assertTrue(output.contains("$it:$coordinate is a version literal"), output) }
        declared.forEach { assertTrue(output.contains("$it:$pluginVersion is a version literal"), output) }
    }

    @Test
    fun ignoresUntrackedAndExcludedScripts() {
        write("samples/build.gradle.kts", app(1))
        assertEquals(TaskOutcome.SUCCESS, runner().build().task(":versionLiterals")!!.outcome)
        assertFails("samples/build.gradle.kts:$coordinate is a version literal")
        write("build.gradle.kts", plugin("excludePatterns.add(\"samples/**\")"))
        assertPasses()
        write("build.gradle.kts", plugin("includePatterns = listOf(\"*.gradle.kts\")"))
        assertPasses()
    }

    @Test
    fun matchesOneAllowlistEntryPerOccurrence() {
        write("app/build.gradle.kts", app(2))
        commitToMain()
        write("version-literal-allowlist.txt", "# existing\n" + entry())
        assertFails("app/build.gradle.kts:$coordinate is a version literal")
        write("version-literal-allowlist.txt", entry() + entry())
        assertPasses()
    }

    @Test
    fun failsOnStaleAllowlistEntry() {
        write("app/build.gradle.kts", app(1))
        write("version-literal-allowlist.txt", entry())
        commitToMain()
        assertPasses()
        write("app/build.gradle.kts", app(0))
        assertFails("version-literal-allowlist.txt lists 'app/build.gradle.kts:$coordinate', which no build script contains.")
        projectDir.resolve("version-literal-allowlist.txt").deleteExisting()
        assertPasses()
    }

    @Test
    fun failsOnGrownAllowlist() {
        write("app/build.gradle.kts", app(1))
        write("version-literal-allowlist.txt", entry())
        commitToMain()
        write("app/build.gradle.kts", app(2))
        write("version-literal-allowlist.txt", entry() + entry())
        commit()
        assertFails("version-literal-allowlist.txt gained 'app/build.gradle.kts:$coordinate' over main.")
    }

    @Test
    fun failsWhenANewAllowlistListsANewLiteral() {
        write("app/build.gradle.kts", app(1))
        write("config/allowed.txt", entry())
        write("build.gradle.kts", plugin("allowlistFile = file(\"config/allowed.txt\")"))
        assertFails("allowed.txt gained 'app/build.gradle.kts:$coordinate' over main.")
    }

    @Test
    fun failsWhenTheBaseRefIsMissing() {
        write("app/build.gradle.kts", app(1))
        write("version-literal-allowlist.txt", entry())
        write("build.gradle.kts", plugin("baseRef = \"absent\""))
        assertFails("version-literals cannot find the merge base with 'absent'.")
    }

    @Test
    fun failsWhenTheAllowlistIsOutsideTheRepository() {
        write("../allowed.txt", entry())
        write("build.gradle.kts", plugin("allowlistFile = file(\"../allowed.txt\")"))
        assertFails("version-literals requires an allowlist inside the git repository.")
    }

    private fun plugin(configuration: String = ""): String =
        """
        plugins { id("conventions.version-literals") }
        versionLiterals {
            baseRef = "main"
            $configuration
        }
        """.trimIndent() + "\n"

    private fun app(dependencies: Int): String =
        "val implementation by configurations.creating\n" +
            "dependencies { implementation($coordinate) }\n".repeat(dependencies)

    private fun entry(): String = "app/build.gradle.kts:$coordinate\n"

    private fun assertPasses() {
        stage()
        assertEquals(TaskOutcome.SUCCESS, runner().build().task(":versionLiterals")!!.outcome)
    }

    private fun assertFails(message: String = "is a version literal"): String {
        stage()
        val output = runner().buildAndFail().output
        assertTrue(output.contains(message), output)
        return output
    }

    private fun runner(): GradleRunner = GradleRunner.create()
        .withProjectDir(projectDir.toFile())
        .withPluginClasspath()
        .withArguments("check")

    private fun commitToMain() {
        commit()
        checkouts.git(projectDir, "branch", "-f", "main")
    }

    private fun commit() {
        stage()
        checkouts.git(projectDir, "commit", "-m", "change")
    }

    private fun stage() = checkouts.git(projectDir, "add", "-A")

    private fun write(path: String, text: String) {
        val file = projectDir.resolve(path)
        file.parent.createDirectories()
        file.writeText(text)
    }
}
