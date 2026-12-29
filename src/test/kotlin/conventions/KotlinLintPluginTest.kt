package conventions

import org.gradle.testkit.runner.BuildResult
import org.gradle.testkit.runner.GradleRunner
import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.deleteExisting
import kotlin.io.path.exists
import kotlin.io.path.moveTo
import kotlin.io.path.readText
import kotlin.io.path.writeText

class KotlinLintPluginTest {
    @TempDir
    lateinit var projectDir: Path

    @BeforeEach
    fun writeBuild() {
        write("gradle.properties", "conventions.version=0.1.0\norg.gradle.jvmargs=-Xmx2g\n")
        write(
            "settings.gradle.kts",
            """
            pluginManagement {
                includeBuild("$checkout")
            }

            plugins {
                id("conventions.settings")
                id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
            }

            dependencyResolutionManagement { repositories { mavenCentral() } }

            listOf("a", "b").filter { file(it).exists() }.forEach { include(it) }
            """.trimIndent() + "\n",
        )
        writeModule()
        write("src/main/kotlin/sample/Sample.kt", kotlinClass("Sample", "internal val value: Int = 1"))
    }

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
            val failed = buildAndFail(task, "--continue")
            assertEquals(TaskOutcome.FAILED, failed.task(":detektBench")!!.outcome, failed.output)
            assertTrue(failed.output.contains("[EmptyFunctionBlock]"), failed.output)
            assertTrue(failed.output.contains("Unnecessary long whitespace"), failed.output)
            assertEquals(null, failed.task(":test"), failed.output)
        }

        writeModule("$bench\nkotlinLint {\n    testDependsOnDetekt = false\n    testDependsOnKtlint = false\n}\n")
        val test = build("test")
        assertEquals(null, test.task(":detekt"), test.output)
        assertEquals(null, test.task(":ktlintCheck"), test.output)
        val check = buildAndFail("check", "--continue").output
        assertTrue(check.contains("[EmptyFunctionBlock]"), check)
        assertTrue(check.contains("Unnecessary long whitespace"), check)

        writeModule("$bench\nkotlinLint { analyzedSourceSets = setOf(\"main\") }\n")
        assertEquals(null, build("check").task(":detektBench"))
        writeModule("kotlinLint { analyzedSourceSets = setOf(\"main\", \"bench\") }\n")
        val unknown = buildAndFail("check").output
        assertTrue(unknown.contains("are not analyzed source sets: [bench]."), unknown)
        writeModule("kotlinLint { additionalSources(\"tset\").from(\"extra\") }\n")
        val misnamed = buildAndFail("check").output
        assertTrue(misnamed.contains("are not analyzed source sets: [tset]."), misnamed)
    }

    @Test
    fun failsWithoutClasspath() {
        writeModule(
            """
            tasks.withType<dev.detekt.gradle.Detekt>().configureEach { libraries.setFrom() }
            tasks.withType<dev.detekt.gradle.DetektCreateBaselineTask>().configureEach { classpath.setFrom("missing") }
            """,
        )
        val output = buildAndFail("detekt", "detektBaseline", "--continue").output
        assertTrue(output.contains(":detektMain has no classpath, so detekt would skip"), output)
        assertTrue(output.contains(":detektBaselineMain has no classpath, so detekt would skip"), output)
    }

    @Test
    fun failsOnlyTheModuleWithUnresolvedCode() {
        writeModules()
        write("b/extra/sample/Extra.kt", kotlinClass("Extra", "val value: Int = missing()"))
        writeModule("kotlinLint { additionalSources(\"main\").from(\"extra\") }\n", "b")
        val failed = buildAndFail("detekt", "detektBaseline", "--parallel", "--continue")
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
        val failed = buildAndFail("check", "--continue")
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
        val shared = buildAndFail("detekt", "--continue")
        assertEquals(TaskOutcome.UP_TO_DATE, shared.task(":detektMain")!!.outcome, shared.output)
        assertEquals(TaskOutcome.FAILED, shared.task(":detektBench")!!.outcome, shared.output)
        build("detektBaselineBench")
        assertTrue(config.resolve("lint-bench.xml").exists())
        build("check")
    }

    @Test
    fun formatsAfterNoCommentsFix() {
        writeModule(plugins = "id(\"conventions.no-comments\")")
        val plan = build("ktlintCheck", "ktlintFormat", "noCommentsFix", "--dry-run").output
        val fix = plan.indexOf(":noCommentsFix SKIPPED")
        listOf("Check", "Format").forEach {
            assertTrue(fix in 0 until plan.indexOf(":runKtlint${it}OverMainSourceSet SKIPPED"), plan)
        }
    }

    @Test
    fun rejectsConflictingEditorConfig() {
        write(".editorconfig", "root = true\n\n[*]\nmax_line_length = 80\n\n[*.{kt,kts}]\nmax_line_length = 120\nindent_size = unset\n")
        build("ktlintCheck")
        write("src/main/kotlin/.editorconfig", "[*.kt]\nktlint_standard_no-unit-return = disabled\n")
        listOf("ktlintCheck", "ktlintFormat").forEach {
            val conflict = buildAndFail(it).output
            assertTrue(conflict.contains("ktlint_standard_no-unit-return is disabled instead of enabled for "), conflict)
            assertFalse(conflict.contains("max_line_length"), conflict)
        }
        writeModule("kotlinLint { formattingOverrides.put(\"ktlint_standard_no-unit-return\", \"disabled\") }\n")
        build("ktlintCheck")
    }

    @Test
    fun appliesFormattingOverridesWithoutEditorConfig() {
        write(
            "src/main/kotlin/sample/Styles.kt",
            """
            package sample

            import java.io.File

            class Styles {
                fun unit(): Unit {
                    println()
                }

                fun value(): Int {
                    return 1
                }
            }
            """.trimIndent() + "\n",
        )
        val rules = listOf("no-unused-imports", "no-unit-return", "function-expression-body")
        val messages = listOf("Unused import", "Unnecessary \"Unit\" return type", "Function body should be replaced with body expression")
        val failed = buildAndFail("ktlintCheck").output
        messages.forEach { assertTrue(failed.contains(it), failed) }
        val overrides = rules.joinToString("\n") { "    formattingOverrides.put(\"ktlint_standard_$it\", \"disabled\")" }
        writeModule("kotlinLint {\n$overrides\n}\n")
        build("ktlintCheck")
    }

    @Test
    fun layersConsumerConfigOverSharedRules() {
        write("src/main/kotlin/sample/Inferred.kt", "package sample\n\nclass Inferred {\n    fun now() = System.nanoTime()\n}\n")
        val shared = buildAndFail("detekt").output
        assertTrue(shared.contains("[LibraryCodeMustSpecifyReturnType]"), shared)

        write("detekt.yml", "conventions:\n  active: true\nlibraries:\n  LibraryCodeMustSpecifyReturnType:\n    active: false\n")
        writeModule("kotlinLint { detektConfig.from(\"detekt.yml\") }\n")
        build("detekt")
        write("src/main/kotlin/sample/Empty.kt", "package sample\n\nclass Empty {\n    fun run() {}\n}\n")
        val defaults = buildAndFail("detekt").output
        assertTrue(defaults.contains("[EmptyFunctionBlock]"), defaults)
    }

    @Test
    fun rejectsReplacingSharedRules() {
        listOf("detekt { config.setFrom(\"detekt.yml\") }", "ktlint { additionalEditorconfig = mapOf() }").forEach {
            writeModule(it)
            val output = buildAndFail("help").output
            assertTrue(output.contains("cannot be changed any further"), output)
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
        val derived = build("detekt", "detektBaseline").output
        listOf("detektMain", "detektBaselineMain").forEach { assertTrue(derived.contains("$it target 21"), derived) }
        writeModule("kotlinLint { detektJvmTarget = \"21\" }\n\n$print")
        val overridden = build("detekt", "detektBaseline").output
        listOf("detektMain", "detektBaselineMain").forEach { assertTrue(overridden.contains("$it target 21"), overridden) }
        writeModule(print)
        assertTrue(build("detekt").output.contains("detektMain target 25"))
    }

    @Test
    fun formatsSharedDirectoryBeforeAnyModuleReadsIt() {
        writeModules()
        write("shared/sample/Shared.kt", "package sample\n\nclass Shared {\n    val  value: Int = 1\n}\n")
        listOf("a", "b").forEach { writeModule("kotlinLint { additionalSources(\"main\").from(\"../shared\") }\n", it) }
        val result = build(":b:ktlintCheck", ":b:detekt", ":a:ktlintCheck", ":b:ktlintFormat", ":a:ktlintFormat", "--parallel")
        val order = result.tasks.map { it.path }
        val format = "runKtlintFormatOverMainSourceSet"
        val lastFormat = order.indexOf(":b:$format")
        assertTrue(order.indexOf(":a:$format") in 0 until lastFormat, result.output)
        listOf(":a:runKtlintCheckOverMainSourceSet", ":b:runKtlintCheckOverMainSourceSet", ":b:detektMain").forEach {
            assertTrue(order.indexOf(it) > lastFormat, result.output)
        }
        assertTrue(projectDir.resolve("shared/sample/Shared.kt").readText().contains("val value"))
    }

    @Test
    fun failsCheckOnEachSharedRuleAndAcceptsTheAlternative() {
        writeModule(plugins = "id(\"conventions.no-comments\")")
        write("src/main/kotlin/sample/Row.kt", "package sample\n\ninternal data class Row(\n    val id: Int,\n    val next: Row?,\n)\n")
        writeRuleSamples(violations)
        val failed = buildAndFail("check", "--continue")
        violations.keys.forEach { assertTrue(failed.output.contains("[$it]"), failed.output) }
        assertEquals(TaskOutcome.FAILED, failed.task(":detektMain")!!.outcome, failed.output)
        assertEquals(TaskOutcome.SUCCESS, failed.task(":noComments")!!.outcome, failed.output)

        writeRuleSamples(
            mapOf(
                "ApplyOnDataClass" to "fun sample(row: Row): Row = row.copy(id = 2)",
                "ChainDepth" to "fun sample(row: Row?): Int? = row?.next?.next?.id",
                "ElseIfChain" to "fun sample(id: Int): Int = if (id == 1) 2 else 0",
                "ListIndexing" to "fun sample(ids: List<Int>): Int? = ids.getOrNull(0)",
                "PositionalBoolean" to "fun sample(on: Boolean): Boolean = on && sample(on = false)",
            ),
        )
        build("check")
        assertTrue(build("check").output.contains("Configuration cache entry reused."))
    }

    @Test
    fun honorsOptionsActiveAndExcludesOfSharedRules() {
        write("src/main/kotlin/sample/Row.kt", "package sample\n\ninternal data class Row(\n    val id: Int,\n    val next: Row?,\n)\n")
        writeRuleSamples(violations)
        write(
            "detekt.yml",
            """
            conventions:
              ApplyOnDataClass:
                excludes: ['**/ApplyOnDataClass.kt']
              ChainDepth:
                maxLinks: 4
              ElseIfChain:
                maxBranches: 3
              ListIndexing:
                active: false
              PositionalBoolean:
                excludes: ['**/Other.kt']
            """.trimIndent() + "\n",
        )
        writeModule("kotlinLint { detektConfig.from(\"detekt.yml\") }\n")
        val output = buildAndFail("detekt").output
        assertEquals(listOf("PositionalBoolean"), violations.keys.filter { output.contains("[$it]") }, output)
    }

    @Test
    fun exemptsTestSourceSetsFromListIndexingInAnyLayout() {
        val layout = "sourceSets.create(\"acceptance\") { kotlin.setSrcDirs(listOf(\"specs\")) }\n"
        val indexing = "internal fun first(ids: List<Int>): Int = ids[0]\n"
        listOf("src/test/kotlin/sample/Unit.kt", "specs/sample/Acceptance.kt").forEach { write(it, "package sample\n\n$indexing") }
        writeModule(layout)
        val undeclared = buildAndFail("detekt", "--continue")
        assertEquals(TaskOutcome.SUCCESS, undeclared.task(":detektTest")!!.outcome, undeclared.output)
        assertEquals(TaskOutcome.FAILED, undeclared.task(":detektAcceptance")!!.outcome, undeclared.output)

        val declared = "$layout\nkotlinLint {\n    testSourceSets.add(\"acceptance\")\n    detektConfig.from(\"detekt.yml\")\n}\n"
        write("detekt.yml", "conventions:\n  ListIndexing:\n    active: true\n")
        writeModule(declared)
        build("detekt", "detektBaseline")
        assertFalse(projectDir.resolve("detekt-baseline-acceptance.xml").exists())

        write("src/main/kotlin/test/Production.kt", "package test\n\n$indexing")
        val production = buildAndFail("detekt", "--continue")
        assertEquals(TaskOutcome.FAILED, production.task(":detektMain")!!.outcome, production.output)
        assertEquals(TaskOutcome.UP_TO_DATE, production.task(":detektAcceptance")!!.outcome, production.output)

        write("detekt.yml", "conventions:\n  ListIndexing:\n    excludes: ['**/Production.kt']\n")
        val replaced = buildAndFail("detekt", "--continue")
        assertEquals(TaskOutcome.SUCCESS, replaced.task(":detektMain")!!.outcome, replaced.output)
        listOf("Test", "Acceptance").forEach {
            assertEquals(TaskOutcome.FAILED, replaced.task(":detekt$it")!!.outcome, replaced.output)
        }

        writeModule("kotlinLint { testSourceSets.add(\"acceptence\") }\n")
        val misnamed = buildAndFail("detekt").output
        assertTrue(misnamed.contains("has unknown source sets in testSourceSets: [acceptence]."), misnamed)
    }

    @Test
    fun runsConsumerRulesAlongsideSharedRules() {
        write(
            "a/build.gradle.kts",
            """
            plugins {
                id("org.jetbrains.kotlin.jvm")
                id("conventions.kotlin-jvm")
            }

            kotlinJvm { javaVersion = 17 }

            dependencies { compileOnly(conventions.detekt.api) }
            """.trimIndent() + "\n",
        )
        write("a/src/main/resources/META-INF/services/dev.detekt.api.RuleSetProvider", "house.HouseRules\n")
        write(
            "a/src/main/kotlin/house/HouseRules.kt",
            """
            package house

            import dev.detekt.api.Config
            import dev.detekt.api.Entity
            import dev.detekt.api.Finding
            import dev.detekt.api.Rule
            import dev.detekt.api.RuleSet
            import dev.detekt.api.RuleSetId
            import dev.detekt.api.RuleSetProvider
            import org.jetbrains.kotlin.psi.KtClass

            class NoLegacyClass(config: Config) : Rule(config, "No class is called Legacy.") {
                override fun visitClass(klass: KtClass) {
                    if (klass.name == "Legacy") report(Finding(Entity.from(klass), "rename it"))
                }
            }

            class HouseRules : RuleSetProvider {
                override val ruleSetId = RuleSetId("house")

                override fun instance() = RuleSet(ruleSetId, listOf(::NoLegacyClass))
            }
            """.trimIndent() + "\n",
        )
        write("detekt.yml", "house:\n  NoLegacyClass:\n    active: true\n")
        writeModule("dependencies { detektPlugins(project(\":a\")) }\n\nkotlinLint { detektConfig.from(\"detekt.yml\") }\n")
        build(":check")
        assertTrue(build(":check").output.contains("Configuration cache entry reused."))

        write("src/main/kotlin/sample/Legacy.kt", kotlinClass("Legacy", "fun first(ids: List<Int>): Int = ids[0]"))
        val failed = buildAndFail(":check").output
        listOf("NoLegacyClass", "ListIndexing").forEach { assertTrue(failed.contains("[$it]"), failed) }
    }

    private fun writeRuleSamples(samples: Map<String, String>) = samples.forEach { (rule, function) ->
        write("src/main/kotlin/sample/$rule.kt", "package sample\n\ninternal class $rule {\n    $function\n}\n")
    }

    private fun writeModules() {
        write(
            "build.gradle.kts",
            """
            plugins {
                alias(conventions.plugins.kotlin.jvm) apply false
                alias(conventions.plugins.detekt) apply false
                alias(conventions.plugins.ktlint) apply false
            }
            """.trimIndent() + "\n",
        )
        listOf("a", "b").forEach {
            writeModule("", it)
            write("$it/src/main/kotlin/sample/Sample.kt", kotlinClass("Sample", "val value: Int = 1"))
        }
    }

    private fun writeModule(
        configuration: String = "",
        directory: String = "",
        plugins: String = "",
        kotlinConvention: String = "id(\"conventions.kotlin-jvm\")",
    ) {
        val external = listOf("kotlin.jvm", "detekt", "ktlint").filter { directory.isEmpty() }.map { "alias(conventions.plugins.$it)" }
        val lines = external + listOf(kotlinConvention, "id(\"conventions.kotlin-lint\")", plugins).filter { it.isNotEmpty() }
        val block = lines.joinToString("\n", "plugins {\n", "\n}\n") { "    $it" }
        val body = configuration.trimIndent().trim()
        write("$directory/build.gradle.kts".removePrefix("/"), if (body.isEmpty()) block else "$block\n$body\n")
    }

    private fun kotlinClass(name: String, member: String): String = "package sample\n\nclass $name {\n    $member\n}\n"

    private fun write(path: String, text: String) {
        val file = projectDir.resolve(path)
        file.parent.createDirectories()
        file.writeText(text)
    }

    private fun build(vararg arguments: String): BuildResult = runner(*arguments).build()

    private fun buildAndFail(vararg arguments: String): BuildResult = runner(*arguments).buildAndFail()

    private fun runner(vararg arguments: String): GradleRunner = GradleRunner.create()
        .withProjectDir(projectDir.toFile())
        .withArguments(*arguments, "--configuration-cache")

    private companion object {
        val violations = mapOf(
            "ApplyOnDataClass" to "fun sample(row: Row): Row = row.apply { println(id) }",
            "ChainDepth" to "fun sample(row: Row?): Int? = row?.next?.next?.next?.id",
            "ElseIfChain" to "fun sample(id: Int): Int = if (id == 1) 2 else if (id == 2) 3 else 4",
            "ListIndexing" to "fun sample(ids: List<Int>): Int = ids[0]",
            "PositionalBoolean" to "fun sample(on: Boolean): Boolean = on && sample(false)",
        )

        @TempDir
        @JvmStatic
        lateinit var checkoutDir: Path

        lateinit var checkout: Path

        @BeforeAll
        @JvmStatic
        fun checkOutPlugins() {
            val checkouts = ProducerCheckout(checkoutDir)
            checkout = checkouts.clone(checkouts.tagged("0.1.0"), "0.1.0", checkoutDir.resolve("gradle-conventions"))
        }
    }
}
