package conventions

import conventions.harness.ConsumerBuild
import conventions.harness.WarmTestKit
import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.writeText

@ExtendWith(WarmTestKit::class)
class TestBudgetTest {
    @TempDir
    lateinit var tempDir: Path

    private val producer by lazy { ProducerCheckout(tempDir).tagged("0.1.0") }

    @Test
    fun passesAtTheBudgetAndFailsAboveIt() {
        writeResult("First", "00:00:00", 60.0)
        writeResult("Second", "00:01:00", 60.0)
        writeResult("Third", "00:02:00", 60.0)
        val passed = gradle().succeeds("checkTestBudget", "-x", "test")
        assertEquals(TaskOutcome.SUCCESS, passed.task(":checkTestBudget")!!.outcome)

        writeResult("Third", "00:02:00.500", 60.0)
        val total = gradle().fails("The tests took 180.5 s, over the total budget of 180 s.", "checkTestBudget", "-x", "test")
        assertFalse(total.output.contains("class budget"), total.output)

        writeResult("Third", "00:00:00", 60.5)
        val slow = gradle().fails("Third took 60.5 s, over the class budget of 60 s.", "checkTestBudget", "-x", "test")
        assertFalse(slow.output.contains("total budget"), slow.output)
    }

    @Test
    fun countsClassesThatRunAtTheSameTimeOnce() {
        List(8) { "Parallel$it" }.forEach { writeResult(it, "00:00:00", 50.0) }
        gradle().succeeds("checkTestBudget", "-x", "test")
    }

    private fun writeResult(name: String, start: String, seconds: Double) {
        producer.resolve("build/test-results/test").createDirectories().resolve("TEST-$name.xml")
            .writeText("<testsuite name=\"$name\" timestamp=\"2026-01-01T${start}Z\" time=\"$seconds\"/>\n")
    }

    private fun gradle() = ConsumerBuild(producer, buildCache = true)
}
