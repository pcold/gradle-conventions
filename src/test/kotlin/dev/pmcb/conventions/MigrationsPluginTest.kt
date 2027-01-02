package dev.pmcb.conventions

import dev.pmcb.conventions.harness.ConsumerBuild
import dev.pmcb.conventions.harness.WarmTestKit
import org.gradle.testkit.runner.BuildResult
import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.createSymbolicLinkPointingTo
import kotlin.io.path.deleteExisting
import kotlin.io.path.moveTo
import kotlin.io.path.writeText

@ExtendWith(WarmTestKit::class)
class MigrationsPluginTest {
    @TempDir
    lateinit var tempDir: Path

    private val repository get() = tempDir.resolve("repository")

    @BeforeEach
    fun writeRepository() {
        repository.createDirectories()
        write(".gitignore", ".gradle/\nbuild/\n")
        write("settings.gradle.kts", "rootProject.name = \"sample\"\n")
        write("build.gradle.kts", buildScript("latestMigrationFile.set(\"db/latest\")"))
        write("db/migration/V1__a.sql", "create table a (id int);\n")
        write("db/migration/V2__b.sql", "create table b (id int);\n")
        write("db/migration/nested/V10__c.sql", "create table c (id int);\n")
        write("db/migration/R__view.sql", "select 1;\n")
        write("db/latest", "nested/V10__c.sql\n")
        git("init", "-b", "main")
        git("config", "user.name", "dev")
        git("config", "user.email", "dev@example.com")
        commit("base")
        git("checkout", "-b", "work")
    }

    @Test
    fun validNewMigrationPassesAndReusesTheConfigurationCache() {
        addValidMigration()
        write("db/migration/R__view.sql", "select 2;\n")
        val first = consumer().succeeds("check")
        assertEquals(TaskOutcome.SUCCESS, first.task(":checkMainMigrations")!!.outcome)
        commit("add")
        consumer().succeeds("check")
        write("db/migration/V1__a.sql", "create table a (id bigint);\n")
        val edited = fail("db/migration/V1__a.sql has landed and was edited")
        assertTrue(edited.output.contains("Configuration cache entry reused."))
    }

    @Test
    fun editOfALandedMigrationFails() {
        write("db/migration/nested/V10__c.sql", "create table c (id bigint);\n")
        fail("db/migration/nested/V10__c.sql has landed and was edited")
        commit("edit")
        fail("db/migration/nested/V10__c.sql has landed and was edited")
    }

    @Test
    fun deletionOfALandedMigrationFails() {
        file("db/migration/V2__b.sql").deleteExisting()
        fail("db/migration/V2__b.sql has landed and was deleted or renamed")
    }

    @Test
    fun renameOfALandedMigrationFails() {
        file("db/migration/V2__b.sql").moveTo(file("db/migration/V11__b.sql"))
        write("db/latest", "V11__b.sql\n")
        commit("rename")
        fail("db/migration/V2__b.sql has landed and was deleted or renamed")
    }

    @Test
    fun modeOnlyChangeFailsByDefault() {
        git("config", "core.fileMode", "false")
        file("db/migration/V2__b.sql").toFile().setExecutable(true)
        val result = fail("db/migration/V2__b.sql has landed and only its file mode changed")
        assertFalse(result.output.contains("was edited"))
    }

    @Test
    fun committedModeChangeFailsWhenTheWorkingFileKeepsItsMode() {
        git("config", "core.fileMode", "false")
        git("update-index", "--chmod=+x", "db/migration/V2__b.sql")
        git("commit", "-m", "mode")
        fail("db/migration/V2__b.sql has landed and only its file mode changed")
    }

    @Test
    fun committedEditFailsWhenCheckoutConversionRestoresTheLandedBytes() {
        git("checkout", "main")
        write("db/migration/V11__d.sql", "select 1;\r\n")
        write("db/latest", "V11__d.sql\n")
        commit("land")
        git("checkout", "-B", "work")
        write("db/migration/V11__d.sql", "select 1;\n")
        commit("convert")
        write("db/migration/V11__d.sql", "select 1;\r\n")
        fail("db/migration/V11__d.sql has landed and was edited")
    }

    @Test
    fun committedDeletionFailsWhenTheFileRemainsOnDisk() {
        git("rm", "--cached", "db/migration/V2__b.sql")
        git("commit", "-m", "delete")
        fail("db/migration/V2__b.sql has landed and was deleted or renamed")
    }

    @Test
    fun modeOnlyChangePassesWhenAllowedButAnEditStillFails() {
        write(
            "build.gradle.kts",
            "import dev.pmcb.conventions.ModeChangePolicy\n" + buildScript("modeChangePolicy.set(ModeChangePolicy.ALLOW)"),
        )
        file("db/migration/V2__b.sql").toFile().setExecutable(true)
        consumer().succeeds("check")
        write("db/migration/V2__b.sql", "create table b (id bigint);\n")
        fail("db/migration/V2__b.sql has landed and was edited")
    }

    @Test
    fun malformedNamesFail() {
        val names = listOf("V11_d.sql", "v11__d.sql", "V11.1__d.sql", "V__d.sql", "V11__.sql", "V11__d.SQL", "11__d.sql")
        names.forEachIndexed { index, name -> write("db/migration/case$index/$name", "select 1;\n") }
        val result = fail("is malformed")
        names.forEachIndexed { index, name -> assertViolation(result, "db/migration/case$index/$name is malformed") }
    }

    @Test
    fun duplicateVersionsFail() {
        write("db/migration/V11__d.sql", "select 1;\n")
        write("db/migration/nested/V011__e.sql", "select 1;\n")
        write("db/latest", "nested/V011__e.sql\n")
        fail("db/migration has duplicate version 11: V11__d.sql, nested/V011__e.sql.")
    }

    @Test
    fun versionTakenOnTheBaseTipFails() {
        git("checkout", "main")
        write("db/migration/V11__main.sql", "select 1;\n")
        write("db/migration/V12__same.sql", "select 1;\n")
        commit("land")
        git("checkout", "work")
        consumer().succeeds("check")
        write("db/migration/V11__work.sql", "select 2;\n")
        write("db/migration/V12__same.sql", "select 2;\n")
        write("db/latest", "V12__same.sql\n")
        val result = fail("db/migration has duplicate version 11: V11__main.sql, V11__work.sql.")
        assertViolation(result, "db/migration/V12__same.sql has a duplicate version: main has a different file with that name.")
        assertFalse(result.output.contains("deleted or renamed"))
    }

    @Test
    fun newVersionNotAboveTheMergeBaseFails() {
        write("db/migration/V5__d.sql", "select 1;\n")
        fail("db/migration/V5__d.sql is new but its version is not above 10")
    }

    @Test
    fun staleLatestMigrationFileFails() {
        write("db/migration/V11__d.sql", "select 1;\n")
        fail("db/latest is stale; its only line must be 'V11__d.sql'")
        file("db/latest").deleteExisting()
        fail("db/latest is stale; its only line must be 'V11__d.sql'")
    }

    @Test
    fun withoutALatestMigrationFileTheOtherChecksStillRun() {
        write("build.gradle.kts", buildScript())
        file("db/latest").deleteExisting()
        write("db/migration/V11__d.sql", "select 1;\n")
        consumer().succeeds("check")
        write("db/migration/V5__e.sql", "select 1;\n")
        fail("db/migration/V5__e.sql is new but its version is not above 10")
    }

    @Test
    fun localGitConfigurationAndReplacementsDoNotHideViolations() {
        git("config", "diff.renames", "true")
        git("config", "core.autocrlf", "true")
        git("config", "core.quotePath", "true")
        write("db/migration/V11__é.sql", "select 1;\n")
        write("db/latest", "V11__é.sql\n")
        consumer().succeeds("check")
        write("db/migration/V2__b.sql", "create table b (id bigint);\n")
        commit("edit")
        git("replace", "main", "work")
        fail("db/migration/V2__b.sql has landed and was edited")
    }

    @Test
    fun convertedLineEndingsPassUntilCommitted() {
        write("db/migration/V2__b.sql", "create table b (id int);\r\n")
        consumer().succeeds("check")
        commit("convert")
        fail("db/migration/V2__b.sql has landed and was edited")
    }

    @Test
    fun symbolicLinkFails() {
        write("shared.sql", "select 1;\n")
        file("db/migration/V11__d.sql").createSymbolicLinkPointingTo(file("shared.sql"))
        fail("db/migration/V11__d.sql is a symbolic link")
    }

    @Test
    fun subprojectsOwnSeparateChainsRelativeToTheRepositoryRoot() {
        write("settings.gradle.kts", "rootProject.name = \"sample\"\ninclude(\"app\")\n")
        val other = "migrations { register(\"other\") { directory.set(\"app/second\"); baseRef.set(\"main\") } }\n"
        write("app/build.gradle.kts", buildScript(directory = "app/first") + other)
        write("app/first/V1__a.sql", "select 1;\n")
        write("app/second/V1__a.sql", "select 1;\n")
        val linked = tempDir.resolve("linked")
        commit("subproject")
        git("worktree", "add", "-b", "linked", linked.toString())
        val both = ALWAYS_RUNS + ("checkOtherMigrations" to "It reads git history that Gradle does not track.")
        val environment = mapOf("GIT_DIR" to repository.resolve(".git/worktrees/linked").toString())
        val result = consumer(linked, environment, both).succeeds(":app:check")
        assertEquals(TaskOutcome.SUCCESS, result.task(":app:checkMainMigrations")!!.outcome)
        assertEquals(TaskOutcome.SUCCESS, result.task(":app:checkOtherMigrations")!!.outcome)
        linked.resolve("app/second/V01__b.sql").writeText("select 1;\n")
        val message = "app/second has duplicate version 1: V01__b.sql, V1__a.sql."
        val failed = consumer(linked).fails(message, ":app:check", "--continue")
        assertEquals(TaskOutcome.SUCCESS, failed.task(":app:checkMainMigrations")!!.outcome)
    }

    @Test
    fun unusableConfigurationFails() {
        write("build.gradle.kts", "plugins { id(\"dev.pmcb.conventions.migrations\") }\n")
        fail("migrations has no configured directory.")
        write("build.gradle.kts", buildScript(directory = "db/missing"))
        fail("migrations directory 'db/missing' must exist")
        write("build.gradle.kts", buildScript(directory = file("db/migration").toRealPath().toString()))
        fail("must exist, be relative to the repository root")
        write("build.gradle.kts", buildScript(baseRef = "origin/missing"))
        fail("migrations cannot resolve base ref 'origin/missing'.")
        git("checkout", "--orphan", "unrelated")
        write("build.gradle.kts", buildScript())
        commit("unrelated")
        fail("migrations cannot find the merge base with 'main'.")
        Files.move(file(".git"), tempDir.resolve("moved"))
        fail("migrations requires a git repository.")
    }

    private fun buildScript(extra: String = "", directory: String = "db/migration", baseRef: String = "main"): String =
        """
        plugins {
            id("dev.pmcb.conventions.migrations")
        }
        migrations {
            register("main") {
                directory.set("$directory")
                baseRef.set("$baseRef")
                $extra
            }
        }
        """.trimIndent() + "\n"

    private fun addValidMigration() {
        write("db/migration/V11__d.sql", "select 1;\n")
        write("db/latest", "V11__d.sql\n")
    }

    private fun assertViolation(result: BuildResult, message: String) {
        assertTrue(result.output.contains(message), result.output)
    }

    private fun fail(message: String): BuildResult = consumer().fails(message, "check")

    private fun consumer(
        directory: Path = repository,
        environment: Map<String, String> = emptyMap(),
        alwaysRuns: Map<String, String> = ALWAYS_RUNS,
    ) = ConsumerBuild(
        directory,
        injectPlugins = true,
        environment = environment,
        alwaysRuns = alwaysRuns,
        daemonArguments = if (environment.isEmpty()) ConsumerBuild.DAEMON_ARGUMENTS else "-Xmx500m -Dseparate.daemon=true",
    )

    private fun file(path: String): Path = repository.resolve(path)

    private fun write(path: String, text: String) {
        file(path).apply { parent.createDirectories() }.writeText(text)
    }

    private fun commit(message: String) {
        git("add", "-A")
        git("commit", "-m", message)
    }

    private fun git(vararg args: String) = ProducerCheckout(tempDir).git(repository, *args)

    companion object {
        val ALWAYS_RUNS = mapOf(
            "checkMainMigrations" to "It reads git history that Gradle does not track.",
        )
    }
}
