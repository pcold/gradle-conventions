package conventions

import conventions.harness.Consumer
import conventions.harness.PluginUnderTest
import conventions.harness.pinned
import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.io.path.writeText

class NoCommentsPluginTest {
    @TempDir
    lateinit var tempDir: Path

    @Test
    fun checkFailsWhenSourceHasCommentThenPassesWithBaseline() {
        val consumer = consumer()
        val detektBaseline = consumer.projectDir.resolve("detekt-baseline.xml")
        detektBaseline.writeText("<SmellBaseline/>\n")
        consumer.append("// hidden")
        consumer.build.fails("NoComments: comment is not allowed.", "check")

        consumer.build.succeeds("noCommentsBaseline")
        assertTrue(consumer.projectDir.resolve("no-comments-baseline.xml").exists())
        assertEquals("<SmellBaseline/>\n", detektBaseline.readText())
        val passed = consumer.build.succeeds("check")
        assertEquals(TaskOutcome.SUCCESS, passed.task(":noComments")!!.outcome)

        val cleaned = consumer.build.succeedsFromClean("check")
        assertEquals(TaskOutcome.SUCCESS, cleaned.task(":generateNoCommentsConfig")!!.outcome)
    }

    @Test
    fun checkUsesABaselineCreatedInTheSameBuild() {
        val consumer = consumer()
        consumer.append("// hidden")
        consumer.build.succeeds("check", "noCommentsBaseline")
    }

    @Test
    fun checkFailsAfterTheBaselineIsRemoved() {
        val consumer = consumer()
        consumer.append("// hidden")
        consumer.build.succeeds("check", "noCommentsBaseline")
        consumer.projectDir.resolve("no-comments-baseline.xml").toFile().delete()
        consumer.build.fails("NoComments: comment is not allowed.", "check")
    }

    private fun consumer() = Consumer(
        ProducerCheckout(tempDir).pinned(tempDir),
        tempDir.resolve("consumer"),
        PluginUnderTest("conventions.no-comments"),
    )
}
