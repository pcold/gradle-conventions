package conventions

import org.gradle.testkit.runner.BuildResult
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ApplicationLauncherTest : ApplicationFixture() {
    @Test
    fun loadsDevelopmentPropertiesIntoEveryLauncher() {
        writeProject(extra = worker)
        val inherited = mapOf("SAMPLE_FILLED" to "inherited", "SAMPLE_EMPTY" to "inherited")
        assertEnvironment("inherited", "inherited", build("run", "worker", environment = inherited))

        write("dev.properties", "SAMPLE_FILLED=first\nSAMPLE_EMPTY=")
        val loaded = build("run", "worker", environment = inherited)
        assertReused(loaded)
        assertEnvironment("first", "inherited", loaded)
        write("dev.properties", "SAMPLE_FILLED=second\nSAMPLE_EMPTY=")
        val changed = build("run", "worker", environment = inherited)
        assertReused(changed)
        assertEnvironment("second", "inherited", changed)

        write("config/local.properties", "SAMPLE_FILLED=configured\nSAMPLE_EMPTY=")
        val settings = "developmentPropertiesFile = \"config/local.properties\"\n$PASS_THROUGH"
        writeProject(settings = settings, extra = worker)
        assertEnvironment("configured", "", build("run", "worker", environment = inherited))
    }

    @Test
    fun rerunsLaunchersWithOutputsWhenEmptyPropertyBehaviorChanges() {
        write("dev.properties", "SAMPLE_FILLED=first\nSAMPLE_EMPTY=")
        val inherited = mapOf("SAMPLE_EMPTY" to "inherited")
        writeProject(extra = seed)
        val ignored = build("seed", environment = inherited)
        assertTrue(ignored.output.contains("seed filled=first empty=[inherited]"), ignored.output)
        writeProject(settings = PASS_THROUGH, extra = seed)
        val passed = build("seed", environment = inherited)
        assertTrue(passed.output.contains("seed filled=first empty=[]"), passed.output)
    }

    @Test
    fun readsDevelopmentPropertiesAsUtf8() {
        val file = projectDir.resolve("dev.properties").toFile()
        listOf("", "\uFEFF").forEach { mark ->
            write("dev.properties", "${mark}SAMPLE_FILLED=größe\nSAMPLE_EMPTY=")
            assertEquals(mapOf("SAMPLE_FILLED" to "größe"), readProperties(file, EmptyPropertyBehavior.IGNORE))
        }
    }

    @Test
    fun rejectsDevelopmentPropertiesThatGitDoesNotIgnore() {
        writeProject()
        write("dev.properties", "SAMPLE_FILLED=secret")
        val checkouts = ProducerCheckout(tempDir)
        checkouts.git(projectDir, "init")
        assertFails("dev.properties is not ignored by Git.", "run")
        write(".gitignore", "dev.properties")
        assertTrue(build("run").output.contains("filled=secret"))
        checkouts.git(projectDir, "add", "--force", "dev.properties")
        assertFails("dev.properties is not ignored by Git.", "run")
    }

    @Test
    fun rejectsDevelopmentPropertiesThatGitCannotCheck() {
        writeProject()
        write("dev.properties", "SAMPLE_FILLED=secret")
        write(".gitignore", "dev.properties")
        write(".git", "gitdir: missing")
        assertFails("dev.properties is ignored: fatal: ", "run")
    }

    private fun assertEnvironment(filled: String, empty: String, result: BuildResult) {
        listOf("main", "worker").forEach {
            assertTrue(result.output.contains("$it filled=$filled empty=[$empty]"), result.output)
        }
    }
}
