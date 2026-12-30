package conventions

import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.io.path.createDirectories
import kotlin.io.path.deleteExisting
import kotlin.io.path.exists
import kotlin.io.path.moveTo
import kotlin.io.path.readText
import kotlin.io.path.writeText

class KotlinLintPluginTest : KotlinLintFixture() {
    @Test
    fun ignoresGeneratedCodeAndReusesConfigurationCache() {
        writeModule(
            """
            sourceSets.create("bench")

            val generate =
                tasks.register("generate") {
                    val directory = layout.projectDirectory.dir("codegen")
                    outputs.dir(directory)
                    doLast {
                        directory.file("Generated.kt").asFile.writeText("package sample\nobject Generated { fun  one( ) = 1 }\n")
                    }
                }

            kotlin.sourceSets.main { kotlin.srcDir(generate) }

            kotlinLint {
                generatedDirectories.from(generate, "src/main/kotlin/sample/nested")
            }
            """,
        )
        val nested = "package sample.nested\nobject Nested { fun  one( ) = 1 }\n"
        write("src/main/kotlin/sample/nested/Nested.kt", nested)
        write("src/main/java/sample/Legacy.java", "package sample;\npublic class Legacy { public int one() { return 1; } }\n")
        write("src/main/kotlin/sample/Uses.kt", kotlinClass("Uses", "val value: Int = Legacy().one() + Generated.one()"))
        write("src/test/kotlin/sample/InternalUse.kt", kotlinClass("InternalUse", "val value: Int = Sample().value"))
        write("src/bench/kotlin/sample/Bench.kt", kotlinClass("Bench", "val value: Int = 1"))

        val lintOnly = build("ktlintCheck", "ktlintFormat")
        assertEquals(null, lintOnly.task(":generate"), lintOnly.output)
        assertEquals(nested, projectDir.resolve("src/main/kotlin/sample/nested/Nested.kt").readText())

        val arguments = arrayOf("check", "detektBaseline", "-x", "test")
        val result = build(*arguments)
        listOf("Main", "Test", "Bench").forEach {
            assertEquals(TaskOutcome.SUCCESS, result.task(":detekt$it")!!.outcome, result.output)
            assertTrue(projectDir.resolve("build/reports/detekt/${it.lowercase()}.html").exists())
            assertTrue(projectDir.resolve("build/reports/detekt/${it.lowercase()}.xml").exists())
        }
        assertFalse(projectDir.resolve("detekt-baseline-main.xml").exists())
        assertTrue(build(*arguments).output.contains("Configuration cache entry reused."))
    }

    @Test
    fun failsCheckAndTestOnViolationsInExtraSourceSet() {
        val bench = "sourceSets.create(\"bench\")\n"
        writeModule(bench)
        write("src/bench/kotlin/sample/Bench.kt", "package sample\n\nclass Bench {\n    fun  run() {}\n}\n")
        listOf("check", "test").forEach { task ->
            val failed = buildAndFail("[EmptyFunctionBlock]", task, "--continue")
            assertEquals(TaskOutcome.FAILED, failed.task(":detektBench")!!.outcome, failed.output)
            assertTrue(failed.output.contains("Unnecessary long whitespace"), failed.output)
            assertEquals(null, failed.task(":test"), failed.output)
        }

        writeModule("$bench\nkotlinLint {\n    testDependsOnDetekt = false\n    testDependsOnKtlint = false\n}\n")
        val test = build("test", alwaysRuns = emptyMap())
        assertEquals(null, test.task(":detekt"), test.output)
        assertEquals(null, test.task(":ktlintCheck"), test.output)
        val check = buildAndFail("[EmptyFunctionBlock]", "check", "--continue").output
        assertTrue(check.contains("Unnecessary long whitespace"), check)

        writeModule("$bench\nkotlinLint { analyzedSourceSets = setOf(\"main\") }\n")
        assertEquals(null, build("check").task(":detektBench"))
        writeModule("kotlinLint { analyzedSourceSets = setOf(\"main\", \"bench\") }\n")
        buildAndFail("are not analyzed source sets: [bench].", "check")
        writeModule("kotlinLint { additionalSources(\"tset\").from(\"extra\") }\n")
        buildAndFail("are not analyzed source sets: [tset].", "check")
    }

    @Test
    fun failsWithoutClasspath() {
        writeModule(
            """
            tasks.withType<dev.detekt.gradle.Detekt>().configureEach { libraries.setFrom() }
            tasks.withType<dev.detekt.gradle.DetektCreateBaselineTask>().configureEach { classpath.setFrom("missing") }
            """,
        )
        val message = ":detektMain has no classpath, so detekt would skip"
        val output = buildAndFail(message, "detekt", "detektBaseline", "--continue").output
        assertTrue(output.contains(":detektBaselineMain has no classpath, so detekt would skip"), output)
    }

    @Test
    fun failsOnlyTheModuleWithUnresolvedCode() {
        writeModules()
        write("b/extra/sample/Extra.kt", kotlinClass("Extra", "val value: Int = missing()"))
        writeModule("kotlinLint { additionalSources(\"main\").from(\"extra\") }\n", "b")
        val failed = buildAndFail("found code that does not resolve", "detekt", "detektBaseline", "--parallel", "--continue")
        listOf("detektMain", "detektBaselineMain").forEach {
            assertEquals(TaskOutcome.SUCCESS, failed.task(":a:$it")!!.outcome, failed.output)
            assertEquals(TaskOutcome.FAILED, failed.task(":b:$it")!!.outcome, failed.output)
            assertTrue(failed.output.contains(":b:$it found code that does not resolve"), failed.output)
        }

        write("b/extra/sample/Extra.kt", kotlinClass("Extra", "val value: org.junit.jupiter.api.Test? = null"))
        writeModule(
            """
            val lintOnly = configurations.create("lintOnly")

            dependencies { lintOnly("org.junit.jupiter:junit-jupiter-api:5.13.4") }

            kotlinLint {
                additionalSources("main").from("extra")
                additionalLintClasspath.from(lintOnly)
            }
            """,
            "b",
        )
        build("detekt", "detektBaseline")
    }

    @Test
    fun keepsDetektAndNoCommentsBaselinesPerSourceSet() {
        writeModule("sourceSets.create(\"bench\")\n", plugins = "id(\"conventions.no-comments\")")
        listOf("main" to "Commented", "bench" to "Bench").forEach { (set, name) ->
            write("src/$set/kotlin/sample/$name.kt", "package sample\n\n// note\nclass $name {\n    fun run() {}\n}\n")
        }
        val failed = buildAndFail("NoComments: comment is not allowed.", "check", "--continue")
        listOf(":detektMain", ":detektBench", ":noComments").forEach {
            assertEquals(TaskOutcome.FAILED, failed.task(it)!!.outcome, failed.output)
        }
        build("detektBaseline", "noCommentsBaseline")
        listOf("detekt-baseline-main.xml", "detekt-baseline-bench.xml", "no-comments-baseline.xml").forEach {
            assertTrue(projectDir.resolve(it).exists(), it)
        }
        build("check")

        projectDir.resolve("detekt-baseline-bench.xml").deleteExisting()
        val config = projectDir.resolve("config").createDirectories()
        projectDir.resolve("detekt-baseline-main.xml").moveTo(config.resolve("lint.xml"))
        writeModule(
            """
            sourceSets.create("bench")

            kotlinLint { baseline = file("config/lint.xml") }
            """,
            plugins = "id(\"conventions.no-comments\")",
        )
        val shared = buildAndFail("[EmptyFunctionBlock]", "detekt", "--continue")
        assertEquals(TaskOutcome.UP_TO_DATE, shared.task(":detektMain")!!.outcome, shared.output)
        assertEquals(TaskOutcome.FAILED, shared.task(":detektBench")!!.outcome, shared.output)
        build("detektBaselineBench")
        assertTrue(config.resolve("lint-bench.xml").exists())
        build("check")
    }

    @Test
    fun rejectsReplacingSharedRules() {
        listOf("detekt { config.setFrom(\"detekt.yml\") }", "ktlint { additionalEditorconfig = mapOf() }").forEach {
            writeModule(it)
            buildAndFail("cannot be changed any further", "help")
        }
    }

    @Test
    fun derivesJvmTargetFromToolchainUnlessOverridden() {
        val print =
            """
            tasks.withType<dev.detekt.gradle.Detekt>().configureEach { println("${'$'}name target " + jvmTarget.get()) }
            tasks.withType<dev.detekt.gradle.DetektCreateBaselineTask>().configureEach { println("${'$'}name target " + jvmTarget.get()) }
            """.trimIndent()
        val toolchain = "kotlin { jvmToolchain(21) }\n"
        writeModule("$toolchain\n$print", kotlinConvention = "")
        val derived = consumer().configurationOutput("detekt", "detektBaseline")
        listOf("detektMain", "detektBaselineMain").forEach { assertTrue(derived.contains("$it target 21"), derived) }
        writeModule("kotlinLint { detektJvmTarget = \"21\" }\n\n$print")
        val overridden = consumer().configurationOutput("detekt", "detektBaseline")
        listOf("detektMain", "detektBaselineMain").forEach { assertTrue(overridden.contains("$it target 21"), overridden) }
        writeModule(print)
        assertTrue(consumer().configurationOutput("detekt").contains("detektMain target 25"))
    }
}
