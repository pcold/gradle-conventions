package conventions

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
import kotlin.io.path.readBytes
import kotlin.io.path.readText
import kotlin.io.path.writeText

class DiffSizePluginTest {
    @TempDir
    lateinit var projectDir: Path

    @TempDir
    lateinit var nongitDir: Path

    @BeforeEach
    fun writeProject() {
        projectDir.resolve(".gitignore").writeText(".gradle/\nbuild/\n")
        projectDir.resolve("settings.gradle.kts").writeText("rootProject.name = \"sample\"\n")
        projectDir.resolve("build.gradle.kts").writeText(
            """
            plugins {
                id("conventions.diff-size")
            }
            diffSize {
                baseRef.set("main")
            }
            """.trimIndent() + "\n",
        )
        git("init", "-b", "main")
        git("config", "user.name", "dev")
        git("config", "user.email", "dev@example.com")
        git("add", "-A")
        git("commit", "-m", "base")
    }

    @Test
    fun overTheCapFails() {
        writeLines("src/main/App.kt", 401)
        val result = runner("check").buildAndFail()
        assertTrue(result.output.contains("over the cap of 400"))
    }

    @Test
    fun committedOverTheCapFails() {
        git("checkout", "-b", "work")
        writeLines("src/main/App.kt", 401)
        git("add", "src/main/App.kt")
        git("commit", "-m", "big")
        val result = runner("check").buildAndFail()
        assertTrue(result.output.contains("401 non-test lines changed"))
        assertTrue(result.output.contains("over the cap of 400"))
    }

    @Test
    fun exactlyTheCapPasses() {
        writeLines("src/main/App.kt", 400)
        val untracked = runner("check").build()
        assertEquals(TaskOutcome.SUCCESS, untracked.task(":diffSize")!!.outcome)
        assertTrue(untracked.output.contains("400 non-test lines changed"))
        git("checkout", "-b", "work")
        git("add", "src/main/App.kt")
        git("commit", "-m", "cap")
        val committed = runner("check").build()
        assertEquals(TaskOutcome.SUCCESS, committed.task(":diffSize")!!.outcome)
        assertTrue(committed.output.contains("400 non-test lines changed"))
    }

    @Test
    fun betweenPlanSizeAndCapWarns() {
        writeLines("src/main/App.kt", 251)
        val result = runner("check").build()
        assertEquals(TaskOutcome.SUCCESS, result.task(":diffSize")!!.outcome)
        assertTrue(result.output.contains("over the plan size of 250"))
    }

    @Test
    fun underThePlanSizePasses() {
        writeLines("src/main/App.kt", 10)
        val result = runner("check", "--configuration-cache").build()
        assertEquals(TaskOutcome.SUCCESS, result.task(":diffSize")!!.outcome)
        assertFalse(result.output.contains("over the plan size"))
        val cached = runner("check", "--configuration-cache").build()
        assertTrue(cached.output.contains("Reusing configuration cache") || cached.output.contains("Configuration cache entry reused"))
    }

    @Test
    fun testOnlyChangesDoNotCount() {
        writeLines("src/test/AppTest.kt", 500)
        val result = runner("check").build()
        assertEquals(TaskOutcome.SUCCESS, result.task(":diffSize")!!.outcome)
        assertTrue(result.output.contains("0 non-test lines changed"))
    }

    @Test
    fun exceptionMarkerBypassesTheCap() {
        writeLines("src/main/App.kt", 401)
        projectDir.resolve("size-exception").writeText("allow\n")
        projectDir.resolve("build.gradle.kts").writeText(
            """
            plugins {
                id("conventions.diff-size")
            }
            diffSize {
                baseRef.set("main")
                exceptionFile.set(layout.projectDirectory.file("size-exception"))
            }
            """.trimIndent() + "\n",
        )
        val result = runner("check").build()
        assertEquals(TaskOutcome.SUCCESS, result.task(":diffSize")!!.outcome)
    }

    @Test
    fun exceptionEnvironmentBypassesTheCap() {
        writeLines("src/main/App.kt", 401)
        projectDir.resolve("build.gradle.kts").writeText(
            """
            plugins {
                id("conventions.diff-size")
            }
            diffSize {
                baseRef.set("main")
                exceptionEnvironment.set("SIZE_EXCEPTION")
            }
            """.trimIndent() + "\n",
        )
        val environment = isolatedEnvironment()
        environment["SIZE_EXCEPTION"] = "1"
        val result = runner("check").withEnvironment(environment).build()
        assertEquals(TaskOutcome.SUCCESS, result.task(":diffSize")!!.outcome)
    }

    @Test
    fun productionCodeInATestPackageCounts() {
        writeLines("src/main/kotlin/com/example/test/Runner.kt", 401)
        val result = runner("check").buildAndFail()
        assertTrue(result.output.contains("401 non-test lines changed"))
        assertTrue(result.output.contains("over the cap of 400"))
    }

    @Test
    fun pureRenameCountsZero() {
        writeLines("src/main/App.kt", 201)
        git("add", "src/main/App.kt")
        git("commit", "-m", "source")
        git("checkout", "-b", "work")
        git("mv", "src/main/App.kt", "src/main/Renamed.kt")
        git("commit", "-m", "rename")
        val result = runner("check").build()
        assertEquals(TaskOutcome.SUCCESS, result.task(":diffSize")!!.outcome)
        assertTrue(result.output.contains("0 non-test lines changed"))
    }

    @Test
    fun autocrlfWarningDoesNotBreakCounting() {
        writeLines("src/main/App.kt", 2)
        git("add", "src/main/App.kt")
        git("commit", "-m", "source")
        git("checkout", "-b", "work")
        git("config", "core.autocrlf", "true")
        writeLines("src/main/App.kt", 3)
        val result = runner("check").build()
        assertEquals(TaskOutcome.SUCCESS, result.task(":diffSize")!!.outcome)
        assertTrue(result.output.contains("1 non-test lines changed"))
    }

    @Test
    fun subprojectHookUsesTheRootWrapper() {
        projectDir.resolve("settings.gradle.kts").writeText("rootProject.name = \"sample\"\ninclude(\"app\")\n")
        projectDir.resolve("build.gradle.kts").writeText("\n")
        projectDir.resolve("app").createDirectories().resolve("build.gradle.kts").writeText(
            """
            plugins {
                id("conventions.diff-size")
            }
            diffSize {
                baseRef.set("main")
            }
            """.trimIndent() + "\n",
        )
        val result = runner(":app:installGitHooks").build()
        assertEquals(TaskOutcome.SUCCESS, result.task(":app:installGitHooks")!!.outcome)
        val hook = projectDir.resolve(".githooks/pre-push").readText()
        assertTrue(hook.contains("./gradlew -p app check"))
        assertFalse(hook.contains("cd \"\$root/app\""))
    }

    @Test
    fun customGitHooksAreLeftAlone() {
        val custom = projectDir.resolve(".git/hooks/pre-commit")
        custom.writeText("#!/bin/sh\nexit 0\n")
        custom.toFile().setExecutable(true, false)
        val result = runner("installGitHooks").build()
        assertEquals(TaskOutcome.SUCCESS, result.task(":installGitHooks")!!.outcome)
        val hooksPath = gitOutputAllowFailure("config", "--local", "--get", "core.hooksPath")
        assertEquals("", hooksPath.trim())
        assertTrue(custom.readText().contains("exit 0"))
    }

    @Test
    fun existingHooksPathIsLeftAlone() {
        git("config", "--local", "core.hooksPath", "custom-hooks")
        val result = runner("installGitHooks").build()
        assertEquals(TaskOutcome.SUCCESS, result.task(":installGitHooks")!!.outcome)
        assertEquals("custom-hooks", gitOutput("config", "--local", "--get", "core.hooksPath").trim())
    }

    @Test
    fun existingPrePushIsLeftAlone() {
        val hook = projectDir.resolve(".githooks/pre-push")
        hook.parent.createDirectories()
        hook.writeText("#!/bin/sh\necho custom\n")
        hook.toFile().setExecutable(true, false)
        val before = hook.readBytes()
        val result = runner("installGitHooks").build()
        assertEquals(TaskOutcome.SUCCESS, result.task(":installGitHooks")!!.outcome)
        assertTrue(before.contentEquals(hook.readBytes()))
        assertTrue(hook.readText().contains("echo custom"))
    }

    @Test
    fun quotedTestPathDoesNotCount() {
        git("checkout", "-b", "work")
        writeLines("src/test/CaféTest.kt", 500)
        git("add", "src/test/CaféTest.kt")
        git("commit", "-m", "test")
        val result = runner("check").build()
        assertEquals(TaskOutcome.SUCCESS, result.task(":diffSize")!!.outcome)
        assertTrue(result.output.contains("0 non-test lines changed"))
    }

    @Test
    fun secondInstallChangesNothing() {
        val first = runner("installGitHooks").build()
        assertEquals(TaskOutcome.SUCCESS, first.task(":installGitHooks")!!.outcome)
        val hook = projectDir.resolve(".githooks/pre-push")
        val beforeBytes = hook.readBytes()
        val beforeTime = Files.getLastModifiedTime(hook)
        val beforeConfig = gitOutput("config", "--local", "--get", "core.hooksPath")
        val beforeList = gitOutput("config", "--local", "--list")
        Thread.sleep(20)
        val second = runner("installGitHooks").build()
        assertEquals(TaskOutcome.SUCCESS, second.task(":installGitHooks")!!.outcome)
        assertTrue(beforeBytes.contentEquals(hook.readBytes()))
        assertEquals(beforeTime, Files.getLastModifiedTime(hook))
        assertEquals(beforeConfig, gitOutput("config", "--local", "--get", "core.hooksPath"))
        assertEquals(beforeList, gitOutput("config", "--local", "--list"))
        assertEquals(".githooks", beforeConfig.trim())
        assertTrue(hook.readText().contains("./gradlew check"))
        assertTrue(Files.isExecutable(hook))
    }

    @Test
    fun missingGitRepositoryFails() {
        nongitDir.resolve("settings.gradle.kts").writeText("rootProject.name = \"nongit\"\n")
        nongitDir.resolve("build.gradle.kts").writeText("plugins { id(\"conventions.diff-size\") }\n")
        val result = GradleRunner.create()
            .withProjectDir(nongitDir.toFile())
            .withPluginClasspath()
            .withEnvironment(isolatedEnvironment())
            .withArguments("diffSize")
            .buildAndFail()
        assertTrue(result.output.contains("diff-size requires a git repository."))
    }

    @Test
    fun shallowCloneWithoutBaseFails() {
        git("checkout", "-b", "feature")
        writeLines("src/main/App.kt", 1)
        git("add", "-A")
        git("commit", "-m", "change")
        val shallow = projectDir.resolve("shallow")
        git("clone", "--depth", "1", "--branch", "feature", projectDir.toUri().toString(), shallow.toString())
        shallow.resolve("settings.gradle.kts").writeText("rootProject.name = \"sample\"\n")
        shallow.resolve("build.gradle.kts").writeText(
            """
            plugins {
                id("conventions.diff-size")
            }
            diffSize {
                baseRef.set("origin/main")
            }
            """.trimIndent() + "\n",
        )
        val result = GradleRunner.create()
            .withProjectDir(shallow.toFile())
            .withPluginClasspath()
            .withEnvironment(isolatedEnvironment())
            .withArguments("diffSize")
            .buildAndFail()
        assertTrue(
            result.output.contains("shallow clone") || result.output.contains("cannot resolve base ref"),
        )
    }

    private fun writeLines(relative: String, count: Int) {
        val file = projectDir.resolve(relative)
        file.parent.createDirectories()
        file.writeText((1..count).joinToString("\n") { "line $it" } + "\n")
    }

    private fun runner(vararg args: String): GradleRunner =
        GradleRunner.create()
            .withProjectDir(projectDir.toFile())
            .withPluginClasspath()
            .withEnvironment(isolatedEnvironment())
            .withArguments(*args)

    private fun isolatedEnvironment(): HashMap<String, String> {
        val emptyConfig = projectDir.resolve("empty-gitconfig")
        if (!Files.exists(emptyConfig)) {
            Files.createFile(emptyConfig)
        }
        val environment = HashMap(System.getenv())
        environment["GIT_CONFIG_GLOBAL"] = emptyConfig.toAbsolutePath().toString()
        environment["GIT_CONFIG_NOSYSTEM"] = "1"
        return environment
    }

    private fun git(vararg args: String) {
        gitOutput(*args)
    }

    private fun gitOutputAllowFailure(vararg args: String): String {
        val emptyConfig = projectDir.resolve("empty-gitconfig")
        if (!Files.exists(emptyConfig)) {
            Files.createFile(emptyConfig)
        }
        val process = ProcessBuilder(
            listOf("git", "-c", "commit.gpgsign=false", "-c", "tag.gpgSign=false") + args,
        )
            .directory(projectDir.toFile())
            .apply {
                environment()["GIT_CONFIG_GLOBAL"] = emptyConfig.toAbsolutePath().toString()
                environment()["GIT_CONFIG_NOSYSTEM"] = "1"
            }
            .start()
        val output = process.inputStream.bufferedReader().readText()
        process.errorStream.bufferedReader().readText()
        process.waitFor()
        return output
    }

    private fun gitOutput(vararg args: String): String {
        val emptyConfig = projectDir.resolve("empty-gitconfig")
        if (!Files.exists(emptyConfig)) {
            Files.createFile(emptyConfig)
        }
        val process = ProcessBuilder(
            listOf("git", "-c", "commit.gpgsign=false", "-c", "tag.gpgSign=false") + args,
        )
            .directory(projectDir.toFile())
            .apply {
                environment()["GIT_CONFIG_GLOBAL"] = emptyConfig.toAbsolutePath().toString()
                environment()["GIT_CONFIG_NOSYSTEM"] = "1"
            }
            .start()
        val output = process.inputStream.bufferedReader().readText()
        val error = process.errorStream.bufferedReader().readText()
        check(process.waitFor() == 0) { output + error }
        return output
    }
}
