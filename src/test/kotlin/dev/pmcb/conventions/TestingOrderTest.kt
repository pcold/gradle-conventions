package dev.pmcb.conventions

import org.gradle.testkit.runner.BuildResult
import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class TestingOrderTest : TestingFixture() {
    @Test
    fun randomizesReplaysAndFiltersSpecs() {
        writeModule()
        val seeded = mapOf("KOTEST_ORDER_SEED" to "42")
        val first = build("test", "-PtestForks=1", environment = seeded)
        assertEquals(specs.toSet(), order(first).map { it.substringBefore(' ') }.toSet(), first.output)
        assertEquals(specs.size * TESTS, order(first).size, first.output)
        assertEquals(specs.size, first.output.lines().count { it.trim() == "KOTEST_ORDER_SEED=42" }, first.output)
        assertNotEquals(order(first).filter { it.startsWith("SampleA") }.sorted(), order(first).filter { it.startsWith("SampleA") })

        val replayed = buildOnce("test", "-PtestForks=1", "--rerun", environment = seeded)
        assertEquals(order(first), order(replayed))
        val unchanged = buildOnce("test", "-PtestForks=1", environment = seeded)
        assertEquals(TaskOutcome.UP_TO_DATE, unchanged.task(":test")!!.outcome)
        assertTrue(unchanged.output.contains("Configuration cache entry reused."), unchanged.output)

        val other = buildOnce("test", "-PtestForks=1", environment = mapOf("KOTEST_ORDER_SEED" to "7"))
        assertEquals(TaskOutcome.SUCCESS, other.task(":test")!!.outcome)
        assertEquals(order(first).toSet(), order(other).toSet())
        assertNotEquals(order(first), order(other))

        val unseeded = List(2) { buildOnce("test", "-PtestForks=1", "--rerun") }
        assertNotEquals(order(unseeded[0]), order(unseeded[1]))
        val replay = buildOnce("test", "-PtestForks=1", environment = mapOf("KOTEST_ORDER_SEED" to seeds(unseeded[1]).single()))
        assertEquals(order(unseeded[1]), order(replay))

        val forked = buildOnce("test", "--rerun")
        assertEquals(2, orderPerFork(forked).size, forked.output)
        val forkedReplay = buildOnce("test", "--rerun", environment = mapOf("KOTEST_ORDER_SEED" to seeds(forked).single()))
        assertEquals(orderPerFork(forked), orderPerFork(forkedReplay))

        val oneSpec = buildOnce("test", "-Dkotest.filter.specs=*SampleA")
        assertEquals(setOf("SampleA"), order(oneSpec).map { it.substringBefore(' ') }.toSet())
        val oneTest = buildOnce("test", "-Dkotest.filter.tests=case 3")
        assertEquals(specs.map { "$it 3" }.toSet(), order(oneTest).toSet())
    }

    @Test
    fun keepsOrderThatSpecsDeclare() {
        writeModule()
        write("src/test/kotlin/OrderedSpecs.kt", orderedSpecs)
        val runs = listOf("42", "7").map { build("test", "-PtestForks=1", environment = mapOf("KOTEST_ORDER_SEED" to it)) }
        fun tests(result: BuildResult, name: String) = order(result).filter { it.startsWith("$name ") }
        runs.forEach { result ->
            listOf("Property", "Function").forEach { name ->
                assertEquals((1..TESTS).map { "$name $it" }, tests(result, name), result.output)
            }
        }
        assertEquals(TESTS, tests(runs[0], "Annotation").size, runs[0].output)
        assertEquals(tests(runs[0], "Annotation"), tests(runs[1], "Annotation"))
    }
}
