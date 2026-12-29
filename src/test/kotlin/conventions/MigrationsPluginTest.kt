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
import kotlin.io.path.createSymbolicLinkPointingTo
import kotlin.io.path.deleteExisting
import kotlin.io.path.moveTo
import kotlin.io.path.writeText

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
        val first = runner("check", "--configuration-cache").build()
        assertEquals(TaskOutcome.SUCCESS, first.task(":checkMainMigrations")!!.outcome)
        commit("add")
        val second = runner("check", "--configuration-cache").build()
        assertTrue(second.output.contains("Configuration cache entry reused."))
        write("db/migration/V1__a.sql", "create table a (id bigint);\n")
        val edited = runner("check", "--configuration-cache").buildAndFail()
        assertTrue(edited.output.contains("Configuration cache entry reused."))
        assertViolation(edited, "db/migration/V1__a.sql has landed and was edited")
    }

    @Test
    fun editOfALandedMigrationFails() {
        write("db/migration/nested/V10__c.sql", "create table c (id bigint);\n")
        assertViolation(fail(), "db/migration/nested/V10__c.sql has landed and was edited")
        commit("edit")
        assertViolation(fail(), "db/migration/nested/V10__c.sql has landed and was edited")
    }

    @Test
    fun deletionOfALandedMigrationFails() {
        file("db/migration/V2__b.sql").deleteExisting()
        assertViolation(fail(), "db/migration/V2__b.sql has landed and was deleted or renamed")
    }

    @Test
    fun renameOfALandedMigrationFails() {
        file("db/migration/V2__b.sql").moveTo(file("db/migration/V11__b.sql"))
        write("db/latest", "V11__b.sql\n")
        commit("rename")
        assertViolation(fail(), "db/migration/V2__b.sql has landed and was deleted or renamed")
    }

    @Test
    fun modeOnlyChangeFailsByDefault() {
        git("config", "core.fileMode", "false")
        file("db/migration/V2__b.sql").toFile().setExecutable(true)
        val result = fail()
        assertViolation(result, "db/migration/V2__b.sql has landed and only its file mode changed")
        assertFalse(result.output.contains("was edited"))
    }

    @Test
    fun committedModeChangeFailsWhenTheWorkingFileKeepsItsMode() {
        git("config", "core.fileMode", "false")
        git("update-index", "--chmod=+x", "db/migration/V2__b.sql")
        git("commit", "-m", "mode")
        assertViolation(fail(), "db/migration/V2__b.sql has landed and only its file mode changed")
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
        assertViolation(fail(), "db/migration/V11__d.sql has landed and was edited")
    }

    @Test
    fun committedDeletionFailsWhenTheFileRemainsOnDisk() {
        git("rm", "--cached", "db/migration/V2__b.sql")
        git("commit", "-m", "delete")
        assertViolation(fail(), "db/migration/V2__b.sql has landed and was deleted or renamed")
    }

    @Test
    fun modeOnlyChangePassesWhenAllowedButAnEditStillFails() {
        write(
            "build.gradle.kts",
            "import conventions.ModeChangePolicy\n" + buildScript("modeChangePolicy.set(ModeChangePolicy.ALLOW)"),
        )
        file("db/migration/V2__b.sql").toFile().setExecutable(true)
        runner("check").build()
        write("db/migration/V2__b.sql", "create table b (id bigint);\n")
        assertViolation(fail(), "db/migration/V2__b.sql has landed and was edited")
    }

    @Test
    fun malformedNamesFail() {
        val names = listOf("V11_d.sql", "v11__d.sql", "V11.1__d.sql", "V__d.sql", "V11__.sql", "V11__d.SQL", "11__d.sql")
        names.forEachIndexed { index, name -> write("db/migration/case$index/$name", "select 1;\n") }
        val result = fail()
        names.forEachIndexed { index, name -> assertViolation(result, "db/migration/case$index/$name is malformed") }
    }

    @Test
    fun duplicateVersionsFail() {
        write("db/migration/V11__d.sql", "select 1;\n")
        write("db/migration/nested/V011__e.sql", "select 1;\n")
        write("db/latest", "nested/V011__e.sql\n")
        assertViolation(fail(), "db/migration has duplicate version 11: V11__d.sql, nested/V011__e.sql.")
    }

    @Test
    fun versionTakenOnTheBaseTipFails() {
        git("checkout", "main")
        write("db/migration/V11__main.sql", "select 1;\n")
        write("db/migration/V12__same.sql", "select 1;\n")
        commit("land")
        git("checkout", "work")
        runner("check").build()
        write("db/migration/V11__work.sql", "select 2;\n")
        write("db/migration/V12__same.sql", "select 2;\n")
        write("db/latest", "V12__same.sql\n")
        val result = fail()
        assertViolation(result, "db/migration has duplicate version 11: V11__main.sql, V11__work.sql.")
        assertViolation(result, "db/migration/V12__same.sql has a duplicate version: main has a different file with that name.")
        assertFalse(result.output.contains("deleted or renamed"))
    }

    @Test
    fun newVersionNotAboveTheMergeBaseFails() {
        write("db/migration/V5__d.sql", "select 1;\n")
        assertViolation(fail(), "db/migration/V5__d.sql is new but its version is not above 10")
    }

    @Test
    fun staleLatestMigrationFileFails() {
        write("db/migration/V11__d.sql", "select 1;\n")
        assertViolation(fail(), "db/latest is stale; its only line must be 'V11__d.sql'")
        file("db/latest").deleteExisting()
        assertViolation(fail(), "db/latest is stale; its only line must be 'V11__d.sql'")
    }

    @Test
    fun withoutALatestMigrationFileTheOtherChecksStillRun() {
        write("build.gradle.kts", buildScript())
        file("db/latest").deleteExisting()
        write("db/migration/V11__d.sql", "select 1;\n")
        runner("check").build()
        write("db/migration/V5__e.sql", "select 1;\n")
        assertViolation(fail(), "db/migration/V5__e.sql is new but its version is not above 10")
    }

    @Test
    fun localGitConfigurationAndReplacementsDoNotHideViolations() {
        git("config", "diff.renames", "true")
        git("config", "core.autocrlf", "true")
        git("config", "core.quotePath", "true")
        write("db/migration/V11__é.sql", "select 1;\n")
        write("db/latest", "V11__é.sql\n")
        runner("check").build()
        write("db/migration/V2__b.sql", "create table b (id bigint);\n")
        commit("edit")
        git("replace", "main", "work")
        assertViolation(fail(), "db/migration/V2__b.sql has landed and was edited")
    }

    @Test
    fun convertedLineEndingsPassUntilCommitted() {
        write("db/migration/V2__b.sql", "create table b (id int);\r\n")
        runner("check").build()
        commit("convert")
        assertViolation(fail(), "db/migration/V2__b.sql has landed and was edited")
    }

    @Test
    fun symbolicLinkFails() {
        write("shared.sql", "select 1;\n")
        file("db/migration/V11__d.sql").createSymbolicLinkPointingTo(file("shared.sql"))
        assertViolation(fail(), "db/migration/V11__d.sql is a symbolic link")
    }

    @Test
    fun subprojectsOwnSeparateChainsRelativeToTheRepositoryRoot() {
        write("settings.gradle.kts", "rootProject.name = \"sample\"\ninclude(\"app\")\n")
        write("gradle.properties", "org.gradle.jvmargs=-Xmx500m -Dseparate.daemon=true\n")
        val other = "migrations { register(\"other\") { directory.set(\"app/second\"); baseRef.set(\"main\") } }\n"
        write("app/build.gradle.kts", buildScript(directory = "app/first") + other)
        write("app/first/V1__a.sql", "select 1;\n")
        write("app/second/V1__a.sql", "select 1;\n")
        val linked = tempDir.resolve("linked")
        commit("subproject")
        git("worktree", "add", "-b", "linked", linked.toString())
        val environment = System.getenv() + ("GIT_DIR" to repository.resolve(".git/worktrees/linked").toString())
        val result = runner(":app:check").withProjectDir(linked.toFile()).withEnvironment(environment).build()
        assertEquals(TaskOutcome.SUCCESS, result.task(":app:checkMainMigrations")!!.outcome)
        assertEquals(TaskOutcome.SUCCESS, result.task(":app:checkOtherMigrations")!!.outcome)
        linked.resolve("app/second/V01__b.sql").writeText("select 1;\n")
        val failed = runner(":app:check", "--continue").withProjectDir(linked.toFile()).buildAndFail()
        assertEquals(TaskOutcome.SUCCESS, failed.task(":app:checkMainMigrations")!!.outcome)
        assertViolation(failed, "app/second has duplicate version 1: V01__b.sql, V1__a.sql.")
    }

    @Test
    fun unusableConfigurationFails() {
        write("build.gradle.kts", "plugins { id(\"conventions.migrations\") }\n")
        assertViolation(fail(), "migrations has no configured directory.")
        write("build.gradle.kts", buildScript(directory = "db/missing"))
        assertViolation(fail(), "migrations directory 'db/missing' must exist")
        write("build.gradle.kts", buildScript(directory = file("db/migration").toRealPath().toString()))
        assertViolation(fail(), "must exist, be relative to the repository root")
        write("build.gradle.kts", buildScript(baseRef = "origin/missing"))
        assertViolation(fail(), "migrations cannot resolve base ref 'origin/missing'.")
        git("checkout", "--orphan", "unrelated")
        write("build.gradle.kts", buildScript())
        commit("unrelated")
        assertViolation(fail(), "migrations cannot find the merge base with 'main'.")
        Files.move(file(".git"), tempDir.resolve("moved"))
        assertViolation(fail(), "migrations requires a git repository.")
    }

    private fun buildScript(extra: String = "", directory: String = "db/migration", baseRef: String = "main"): String =
        """
        plugins {
            id("conventions.migrations")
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

    private fun fail(): BuildResult = runner("check").buildAndFail()

    private fun runner(vararg args: String): GradleRunner =
        GradleRunner.create()
            .withProjectDir(repository.toFile())
            .withPluginClasspath()
            .withArguments(*args)

    private fun file(path: String): Path = repository.resolve(path)

    private fun write(path: String, text: String) {
        file(path).apply { parent.createDirectories() }.writeText(text)
    }

    private fun commit(message: String) {
        git("add", "-A")
        git("commit", "-m", message)
    }

    private fun git(vararg args: String) = ProducerCheckout(tempDir).git(repository, *args)
}
