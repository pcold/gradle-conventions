package dev.pmcb.conventions

import dev.pmcb.conventions.harness.ConsumerBuild
import dev.pmcb.conventions.harness.WarmTestKit
import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.readText
import kotlin.io.path.writeText

@ExtendWith(WarmTestKit::class)
class TestTimeTest {
    @TempDir
    lateinit var tempDir: Path

    private val producer by lazy { ProducerCheckout(tempDir).tagged("0.1.0") }

    @BeforeEach
    fun capAtThreeMinutes() {
        val script = producer.resolve("build.gradle.kts")
        val (before, after) = script.readText().split(Regex("capMinutes = \\d+"), limit = 2)
        script.writeText("${before}capMinutes = 3$after")
    }

    @Test
    fun passesUpToTheCapWithoutAClassLimit() {
        writeResult("Long", "00:00:00", 180.0)
        repeat(5) { writeResult("Parallel$it", "00:01:00", 100.0) }
        val result = gradle().succeeds("checkTestTime", "-x", "test")
        assertEquals(TaskOutcome.SUCCESS, result.task(":checkTestTime")!!.outcome)
    }

    @Test
    fun failsCheckOverTheCapWithTheFiveSlowestClasses() {
        listOf(20.0, 60.0, 10.0, 50.0, 30.0, 40.5).forEachIndexed { index, seconds ->
            writeResult("Class$index", "00:0$index:00", seconds)
        }
        val message = """
            The tests took 340.5 s, over the cap of 180.0 s. The slowest classes:
            60.0 s Class1
            50.0 s Class3
            40.5 s Class5
            30.0 s Class4
            20.0 s Class0
            To measure again, run ./gradlew test --rerun checkTestTime.
        """.trimIndent()
        val result = gradle().failsOnce(message, "check", "-x", "test")
        assertEquals(TaskOutcome.FAILED, result.task(":checkTestTime")!!.outcome)
        assertFalse("Class2" in result.output, result.output)
    }

    private fun writeResult(name: String, start: String, seconds: Double) {
        producer.resolve("build/test-results/test").createDirectories().resolve("TEST-$name.xml")
            .writeText("<testsuite name=\"$name\" timestamp=\"2026-01-01T${start}Z\" time=\"$seconds\"/>\n")
    }

    private fun gradle() = ConsumerBuild(producer, buildCache = true)
}
