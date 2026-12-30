package conventions

import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.io.path.readText

class KotlinLintExceptionRulesTest : KotlinLintFixture() {
    @Test
    fun failsOnMutabilityExceptionsMoneyAndReasonlessSuppressions() {
        writeRuleModule()
        write("src/main/kotlin/sample/Counter.kt", kotlinClass("Counter", "var count: Int = 0"))
        write("src/main/kotlin/sample/Invoice.kt", kotlinClass("Invoice", "val price: Double = 1.0\n    val fee: Float = 1.0f"))
        write("src/main/kotlin/sample/Swallowing.kt", catching("Swallowing", "println(failure.message)"))
        write("src/main/kotlin/sample/Dropping.kt", catching("Dropping", "log.warn { \"failed\" }"))
        write("src/main/kotlin/sample/Waived.kt", kotlinClass("Waived", "@Suppress(\"VarInProduction\")\n    var count: Int = 0"))
        write("src/main/kotlin/sample/WaivedFile.kt", "@file:Suppress(\"all\")\n\n" + kotlinClass("WaivedFile", "var count: Int = 0"))
        val failed = buildAndFail("[VarInProduction]", "check", "--continue")
        assertEquals(TaskOutcome.SUCCESS, failed.task(":noComments")!!.outcome, failed.output)
        val expected = setOf(
            "Counter" to "VarInProduction",
            "Invoice" to "MoneyAsBinaryFloat",
            "Swallowing" to "CaughtExceptionLogging",
            "Dropping" to "CaughtExceptionLogging",
            "Waived" to "ForbiddenSuppress/Waiver",
            "WaivedFile" to "ForbiddenSuppress/Waiver",
        )
        assertEquals(expected, findings(failed), failed.output)
        listOf("`price` is Double", "`fee` is Float", "swallows the exception", "drops the caught exception").forEach {
            assertTrue(failed.output.contains(it), failed.output)
        }
    }

    @Test
    fun passesLoggedExceptionsReasonedSuppressionsAndTestCode() {
        writeRuleModule("listOf(\"integrationTest\", \"testFixtures\").forEach(sourceSets::create)")
        write("src/main/kotlin/sample/Logged.kt", catching("Logged", "log.warn(failure) { \"failed\" }"))
        write("src/main/kotlin/sample/LoggedToSlf4j.kt", catching("LoggedToSlf4j", "slf4j.error(\"failed\", failure)"))
        write(
            "src/main/kotlin/sample/Waived.kt",
            "package sample\n\nclass Waived {\n    @Suppress(\"VarInProduction\") // because it is a cursor\n    var count: Int = 0\n\n" +
                "    @Suppress(\"conventions:MoneyAsBinaryFloat\") // because a chart plots it\n    val price: Double = 1.0\n}\n",
        )
        val swallowing = "val count: Int =\n        try {\n            1\n        } catch (_: IllegalStateException) {\n            0\n        }"
        listOf("test", "integrationTest", "testFixtures").forEach {
            write("src/$it/kotlin/sample/Fake.kt", kotlinClass("Fake", "internal var number: Int = 0\n    $swallowing"))
        }
        val arguments = arrayOf("check", "-x", "test")
        build(*arguments)
        assertTrue(build(*arguments).output.contains("Configuration cache entry reused."))
    }

    @Test
    fun configuresAndDisablesEachRuleIndependently() {
        writeRuleModule("kotlinLint { detektConfig.from(\"detekt.yml\") }")
        write("src/main/kotlin/sample/Counter.kt", kotlinClass("Counter", "var count: Int = 0"))
        write("src/main/kotlin/sample/Invoice.kt", kotlinClass("Invoice", "val price: Double = 1.0"))
        write("src/main/kotlin/sample/Payroll.kt", kotlinClass("Payroll", "val payout: Double = 1.0"))
        write("src/main/kotlin/sample/Bonus.kt", kotlinClass("Bonus", "val bonus: Double = 1.0"))
        write("src/main/kotlin/sample/Swallowing.kt", catching("Swallowing", "println(failure.message)"))
        write("src/main/kotlin/sample/Waived.kt", kotlinClass("Waived", "@Suppress(\"VarInProduction\")\n    var count: Int = 0"))
        listOf("libraries:ForbiddenPublicDataClass" to "Library", "MagicNumber" to "Style").forEach { (target, name) ->
            write("src/main/kotlin/sample/$name.kt", kotlinClass(name, "@Suppress(\"$target\")\n    val count: Int = 0"))
        }
        val shared = mapOf(
            "CaughtExceptionLogging" to setOf("Swallowing"),
            "ForbiddenSuppress/Waiver" to setOf("Waived"),
            "MoneyAsBinaryFloat" to setOf("Invoice"),
            "VarInProduction" to setOf("Counter"),
        )
        shared.keys.forEach { disabled ->
            write("detekt.yml", "conventions:\n  $disabled:\n    active: false\n")
            val remaining = (shared - disabled).flatMap { (rule, files) -> files.map { it to rule } }.toSet()
            val failed = buildAndFail("[${(shared.keys - disabled).first()}]", "detekt")
            assertEquals(remaining, findings(failed), failed.output)
        }

        fun moneyFiles(options: String): Set<String> {
            write("detekt.yml", "conventions:\n  MoneyAsBinaryFloat:\n    $options\n")
            return findings(buildAndFail("[MoneyAsBinaryFloat]", "detekt")).filter { it.second == "MoneyAsBinaryFloat" }.map { it.first }.toSet()
        }
        assertEquals(setOf("Invoice", "Payroll"), moneyFiles("additionalMoneyTokens: ['payout']"))
        assertEquals(setOf("Bonus"), moneyFiles("moneyTokens: ['bonus']"))

        write("detekt.yml", "conventions:\n  ForbiddenSuppress/Waiver:\n    additionalRuleSetIds: ['libraries', 'style']\n")
        write("src/main/kotlin/sample/Alias.kt", kotlinClass("Alias", "@Suppress(\"unused\")\n    private val hidden: Int = 0"))
        val waivers = findings(buildAndFail("[ForbiddenSuppress/Waiver]", "detekt"))
            .filter { it.second == "ForbiddenSuppress/Waiver" }.map { it.first }.toSet()
        assertEquals(setOf("Waived", "Library", "Style", "Alias"), waivers)
        write("detekt.yml", "conventions:\n  ForbiddenSuppress/Waiver:\n    additionalRuleSetIds: ['missing']\n")
        buildAndFail("Waiver found no rule set `missing` from additionalRuleSetIds", "detektMain")
    }

    @Test
    fun sharesDefaultMoneyTokensWithConsumerTests() {
        writeRuleModule("dependencies { testRuntimeOnly(kotlinLint.moneyTokenResources) }", "id(\"conventions.testing\")")
        write(
            "src/test/kotlin/sample/MoneyTokensSpec.kt",
            """
            package sample

            import io.kotest.core.spec.style.FunSpec
            import io.kotest.matchers.collections.shouldContain

            class MoneyTokensSpec :
                FunSpec({
                    test("reads the shared defaults") {
                        val resource = checkNotNull(MoneyTokensSpec::class.java.getResource("/conventions/money-tokens.txt"))
                        resource.readText().lines() shouldContain "premium"
                    }
                })
            """.trimIndent() + "\n",
        )
        assertEquals(TaskOutcome.SUCCESS, build("test").task(":test")!!.outcome)
        assertTrue(build("test").output.contains("Configuration cache entry reused."))
    }

    private fun writeRuleModule(configuration: String = "", plugins: String = "id(\"conventions.no-comments\")") = writeModule(
        """
        dependencies {
            implementation("io.github.oshai:kotlin-logging-jvm:8.0.7")
            implementation("org.slf4j:slf4j-api:2.0.20")
        }

        """.trimIndent() + "\n" + configuration,
        plugins = plugins,
    )

    private fun catching(name: String, handler: String): String =
        """
        package sample

        import io.github.oshai.kotlinlogging.KotlinLogging
        import org.slf4j.LoggerFactory

        class $name {
            internal val log = KotlinLogging.logger {}
            internal val slf4j = LoggerFactory.getLogger("sample")

            fun run(work: () -> Unit) {
                try {
                    work()
                } catch (failure: IllegalStateException) {
                    $handler
                }
            }
        }
        """.trimIndent() + "\n"
}
