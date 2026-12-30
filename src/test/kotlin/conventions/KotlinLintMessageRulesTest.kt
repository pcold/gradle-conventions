package conventions

import org.gradle.testkit.runner.BuildResult
import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class KotlinLintMessageRulesTest : KotlinLintFixture() {
    @Test
    fun checksValuesInLogAndFailureMessages() {
        writeMessageModule()
        val unsafe = listOf(
            "log.info { \"row \$row\" }",
            "log.atWarn { message = \"row \$row\" }",
            "error(\"row \$row\")",
            "require(count > 0) { \"row \$row\" }",
        )
        unsafe.forEachIndexed { index, statement -> writeMessages("Unsafe$index", statement) }
        val failed = buildAndFail("[UnsafeMessageInterpolation]", "check")
        assertEquals(TaskOutcome.FAILED, failed.task(":detektMain")!!.outcome, failed.output)
        assertEquals(unsafe.indices.map { "Unsafe$it" }.toSet(), messageFindings(failed), failed.output)
        assertTrue(failed.output.contains("`\$row` is of type Row, so this message can expose its content"), failed.output)

        write("detekt.yml", "conventions:\n  UnsafeMessageInterpolation:\n    additionalSafeTypes: ['sample.Row']\n")
        writeMessages("Safe", "log.info { \"\$LIMIT \$count \$id\" }", "check(count > 0) { \"\$LIMIT \$count \$id\" }")
        build("check")
    }

    @Test
    fun checksAdditionalMessageCallsAndRejectsMalformedOnes() {
        writeMessageModule()
        writeMessages("Mapped", "throw ApplicationFailure.newNonRetryableFailure(\"row \$row\", \"type\")")
        writeMessages("Detail", "throw ApplicationFailure.newFailure(\"count \$count\", \"type\", row)")
        build("detekt")

        val option = "conventions:\n  UnsafeMessageInterpolation:\n    additionalMessageCalls:"
        write("detekt.yml", "$option ['io.temporal.failure.ApplicationFailure.new*=0']\n")
        val mapped = buildAndFail("[UnsafeMessageInterpolation]", "detekt")
        assertEquals(setOf("Mapped"), messageFindings(mapped), mapped.output)
        write("detekt.yml", "$option ['reject']\n")
        buildAndFail("in `additionalMessageCalls`, not `reject`.", "detekt")
    }

    @Test
    fun skipsMessagesInTestSourceSetsUnlessExcludesChange() {
        val added = listOf("integrationTest", "testFixtures", "acceptance")
        writeMessageModule(
            "listOf(${added.joinToString { "\"$it\"" }}).forEach(sourceSets::create)",
            "testSourceSets.add(\"acceptance\")",
        )
        (added + "test").forEach { writeMessages("In${it.replaceFirstChar(Char::uppercase)}", "error(\"row \$row\")", sourceSet = it) }
        build("detekt")

        write("detekt.yml", "conventions:\n  UnsafeMessageInterpolation:\n    excludes: ['**/src/test/**']\n")
        val failed = buildAndFail("[UnsafeMessageInterpolation]", "detekt", "--continue")
        assertEquals(setOf("InIntegrationTest", "InTestFixtures", "InAcceptance"), messageFindings(failed), failed.output)
    }

    private fun writeMessageModule(sets: String = "", lint: String = "") {
        val libraries = listOf("io.github.oshai:kotlin-logging-jvm:8.0.7", "io.temporal:temporal-sdk:1.42.0")
        val dependencies = libraries.joinToString("\n") { "        add(implementationConfigurationName, \"$it\")" }
        val options = listOf("detektConfig.from(\"detekt.yml\")", lint).filter { it.isNotEmpty() }.joinToString("\n") { "    $it" }
        writeModule(
            "$sets\n\ndependencies {\n    sourceSets.configureEach {\n$dependencies\n    }\n}\n\nkotlinLint {\n$options\n}\n",
        )
        write("detekt.yml", "conventions:\n  active: true\n")
    }

    private fun writeMessages(name: String, vararg statements: String, sourceSet: String = "main") {
        val imports = listOf("io.github.oshai.kotlinlogging.KotlinLogging", "io.temporal.failure.ApplicationFailure")
            .filter { import -> statements.any { it.contains(import.substringAfterLast('.')) } || import.endsWith("KotlinLogging") }
        val body = statements.joinToString("\n") { "    $it" }
        write(
            "src/$sourceSet/kotlin/sample/$name.kt",
            "package sample\n\n${imports.joinToString("\n") { "import $it" }}\n\nprivate val log = KotlinLogging.logger {}\n\n" +
                "fun run$name(\n    row: Row,\n    count: Int,\n    id: Id,\n) {\n    log.info { \"\$count \$id\" }\n    println(row)\n$body\n}\n",
        )
        write("src/$sourceSet/kotlin/sample/Row.kt", "package sample\n\ndata class Row(\n    val name: String,\n)\n")
        write("src/$sourceSet/kotlin/sample/Id.kt", "package sample\n\n@JvmInline\nvalue class Id(\n    val value: String,\n)\n")
        write("src/$sourceSet/kotlin/sample/Limit.kt", "package sample\n\nconst val LIMIT: String = \"limit\"\n")
    }

    private fun messageFindings(result: BuildResult): Set<String> =
        Regex("""(\w+)\.kt:\d+:\d+ .*\[UnsafeMessageInterpolation]""").findAll(result.output).map { it.groupValues[1] }.toSet()
}
