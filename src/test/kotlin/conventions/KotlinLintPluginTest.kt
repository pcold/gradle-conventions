package conventions

import conventions.harness.ConsumerBuild
import org.gradle.testkit.runner.BuildResult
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
            val conflict = buildAndFail("ktlint_standard_no-unit-return is disabled instead of enabled for ", it).output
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
        val failed = buildAndFail(messages.first(), "ktlintCheck").output
        messages.forEach { assertTrue(failed.contains(it), failed) }
        val overrides = rules.joinToString("\n") { "    formattingOverrides.put(\"ktlint_standard_$it\", \"disabled\")" }
        writeModule("kotlinLint {\n$overrides\n}\n")
        build("ktlintCheck")
    }

    @Test
    fun layersConsumerConfigOverSharedRules() {
        write("src/main/kotlin/sample/Inferred.kt", "package sample\n\nclass Inferred {\n    fun now() = System.nanoTime()\n}\n")
        buildAndFail("[LibraryCodeMustSpecifyReturnType]", "detekt")

        write("detekt.yml", "conventions:\n  active: true\nlibraries:\n  LibraryCodeMustSpecifyReturnType:\n    active: false\n")
        writeModule("kotlinLint { detektConfig.from(\"detekt.yml\") }\n")
        build("detekt")
        write("src/main/kotlin/sample/Empty.kt", "package sample\n\nclass Empty {\n    fun run() {}\n}\n")
        buildAndFail("[EmptyFunctionBlock]", "detekt")
    }

    @Test
    fun enforcesFrameworkRulesWithFixtureTypes() {
        writeFrameworkModule()
        write("src/main/kotlin/sample/Api.kt", api("get(\"/items\") { call.respondText(\"\") }", "call.respondText(\"\")", "String"))
        write("src/main/kotlin/sample/Work.kt", work("withContext(dispatcher) { transactor.run { 1 } }", "?.toIntOrNull()"))
        build("detekt")

        write("detekt.yml", frameworkRules)
        val failed = buildAndFail("[RouteDispatcherShape]", "check")
        val findings = Regex("""(\w+)\.kt:\d+:\d+ (.*) \[(\w+)]""").findAll(failed.output).map { it.groupValues.drop(1) }.toSet()
        val expected = setOf(
            listOf("Api", "`routing` holds only calls to route functions; move this into a `Route.xxxModule()` function", "RouteDispatcherShape"),
            listOf("Api", "the body of `get` must be one call to a private `RoutingContext` function in this file", "RouteDispatcherShape"),
            listOf("Api", "`String` is not a sealed error hierarchy; use one, so that a `when` over the error is exhaustive", "SealedResultError"),
            listOf("Api", "kotlin.Result has no typed error; return fixture.Reply or fixture.Outcome", "SealedResultError"),
            listOf(
                "Work",
                "a fixture.Transactor call inside `withContext`; drop the `withContext`, because fixture.Transactor picks its own dispatcher",
                "TransactorInWithContext",
            ),
            listOf(
                "Work",
                "a malformed query parameter can read as an absent one here; use fixture.intParam or fixture.longParam",
                "SilentQueryParam",
            ),
        )
        assertEquals(expected, findings, failed.output)

        write("src/main/kotlin/sample/Api.kt", api("itemModule()", "list()", "Refusal", ": Long = System.nanoTime()"))
        write("src/main/kotlin/sample/Work.kt", work("transactor.run { withContext(dispatcher) { 1 } }", ""))
        build("check")
    }

    @Test
    fun failsWhenAnEnabledFrameworkRuleLacksItsRequiredName() {
        writeFrameworkModule()
        val required = mapOf(
            "SealedResultError" to "resultType",
            "SilentQueryParam" to "queryParserFunction",
            "TransactorInWithContext" to "transactionType",
        )
        required.forEach { (rule, option) ->
            write("detekt.yml", "conventions:\n  $rule:\n    active: true\n    ${option}s: ['fixture.Name']\n")
            buildAndFail("$rule is active, but its required option `$option` is not set.", "check")
        }
    }

    private fun writeFrameworkModule() {
        writeModule(
            """
            dependencies {
                implementation(conventions.ktor.server.core)
                implementation(conventions.kotlinx.coroutines.core)
            }

            kotlinLint { detektConfig.from("detekt.yml") }
            """,
        )
        write("detekt.yml", "conventions:\n  active: true\n")
        write(
            "src/main/kotlin/fixture/Fixture.kt",
            """
            package fixture

            import io.ktor.server.application.ApplicationCall

            class Reply<out T, out E>

            class Outcome<out T, out E>

            sealed interface Refusal

            class Transactor {
                suspend fun <T> run(block: suspend () -> T): T = block()
            }

            fun ApplicationCall.intParam(name: String): Int? = request.queryParameters[name]?.toInt()
            """.trimIndent() + "\n",
        )
    }

    private fun api(mount: String, handler: String, error: String, attempt: String = ": Result<Int> = runCatching { 1 }"): String =
        """
        package sample

        import fixture.Outcome
        import fixture.Refusal
        import fixture.Reply
        import io.ktor.server.application.Application
        import io.ktor.server.response.respondText
        import io.ktor.server.routing.Route
        import io.ktor.server.routing.RoutingContext
        import io.ktor.server.routing.get
        import io.ktor.server.routing.post
        import io.ktor.server.routing.routing

        fun Application.api() {
            routing {
                $mount
            }
        }

        fun Route.itemModule() {
            get("/items") { $handler }
            post("/items") { list() }
        }

        private suspend fun RoutingContext.list() {
            call.respondText("")
        }

        fun outcome(): Outcome<Int, $error> = Outcome()

        fun reply(): Reply<Int, Refusal> = Reply()

        fun attempt()$attempt
        """.trimIndent() + "\n"

    private fun work(transaction: String, parse: String): String =
        """
        package sample

        import fixture.Transactor
        import io.ktor.server.application.ApplicationCall
        import kotlinx.coroutines.CoroutineDispatcher
        import kotlinx.coroutines.withContext

        suspend fun work(
            transactor: Transactor,
            dispatcher: CoroutineDispatcher,
        ): Int = $transaction

        fun limit(call: ApplicationCall): Any? = call.request.queryParameters["limit"]$parse
        """.trimIndent() + "\n"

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
        val arguments = arrayOf(":b:ktlintCheck", ":b:detekt", ":a:ktlintCheck", ":b:ktlintFormat", ":a:ktlintFormat", "--parallel")
        val result = consumer().succeedsFromClean(*arguments)
        val order = result.tasks.map { it.path }
        val format = "runKtlintFormatOverMainSourceSet"
        val lastFormat = order.indexOf(":b:$format")
        assertTrue(order.indexOf(":a:$format") in 0 until lastFormat, result.output)
        listOf(":a:runKtlintCheckOverMainSourceSet", ":b:runKtlintCheckOverMainSourceSet", ":b:detektMain").forEach {
            assertTrue(order.indexOf(it) > lastFormat, result.output)
        }
        assertTrue(projectDir.resolve("shared/sample/Shared.kt").readText().contains("val value"))
        build(*arguments)
    }

    @Test
    fun failsCheckOnEachSharedRuleAndAcceptsTheAlternative() {
        writeModule(plugins = "id(\"conventions.no-comments\")")
        write("src/main/kotlin/sample/Row.kt", "package sample\n\ninternal data class Row(\n    val id: Int,\n    val next: Row?,\n)\n")
        writeRuleSamples(violations)
        val failed = buildAndFail("[ChainDepth]", "check", "--continue")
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
        val output = buildAndFail("[PositionalBoolean]", "detekt").output
        assertEquals(listOf("PositionalBoolean"), violations.keys.filter { output.contains("[$it]") }, output)
    }

    @Test
    fun exemptsTestSourceSetsInAnyLayout() {
        val layout = "sourceSets.create(\"acceptance\") { kotlin.setSrcDirs(listOf(\"specs\")) }\n"
        val indexing = "internal fun first(ids: List<Int>): Int = ids[0]\n"
        write("src/test/kotlin/sample/Unit.kt", "package sample\n\n$indexing")
        val swallowing = "fun run(): Int =\n        try {\n            1\n        } catch (_: IllegalStateException) {\n            0\n        }"
        write("specs/sample/Acceptance.kt", kotlinClass("Acceptance", "internal var count: Int = 0\n\n    $swallowing") + "\n$indexing")
        writeModule(layout)
        val undeclared = buildAndFail("[ListIndexing]", "detekt", "--continue")
        assertEquals(TaskOutcome.SUCCESS, undeclared.task(":detektTest")!!.outcome, undeclared.output)
        assertEquals(setOf("Acceptance" to "CaughtExceptionLogging", "Acceptance" to "VarInProduction"), findings(undeclared), undeclared.output)

        val declared = "$layout\nkotlinLint {\n    testSourceSets.add(\"acceptance\")\n    detektConfig.from(\"detekt.yml\")\n}\n"
        write("detekt.yml", "conventions:\n  ListIndexing:\n    active: true\n")
        writeModule(declared)
        build("detekt", "detektBaseline")
        assertFalse(projectDir.resolve("detekt-baseline-acceptance.xml").exists())

        write("src/main/kotlin/test/Production.kt", "package test\n\n$indexing")
        val production = buildAndFail("[ListIndexing]", "detekt", "--continue")
        assertEquals(TaskOutcome.FAILED, production.task(":detektMain")!!.outcome, production.output)
        assertEquals(TaskOutcome.UP_TO_DATE, production.task(":detektAcceptance")!!.outcome, production.output)

        write("detekt.yml", "conventions:\n  ListIndexing:\n    excludes: ['**/Production.kt']\n")
        val replaced = buildAndFail("[ListIndexing]", "detekt", "--continue")
        assertEquals(TaskOutcome.SUCCESS, replaced.task(":detektMain")!!.outcome, replaced.output)
        listOf("Test", "Acceptance").forEach {
            assertEquals(TaskOutcome.FAILED, replaced.task(":detekt$it")!!.outcome, replaced.output)
        }

        writeModule("kotlinLint { testSourceSets.add(\"acceptence\") }\n")
        buildAndFail("has unknown source sets in testSourceSets: [acceptence].", "detekt")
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
        build("check")

        write("src/main/kotlin/sample/Legacy.kt", kotlinClass("Legacy", "fun first(ids: List<Int>): Int = ids[0]"))
        val failed = buildAndFail("[NoLegacyClass]", "check").output
        assertTrue(failed.contains("[ListIndexing]"), failed)
    }

    private fun writeRuleSamples(samples: Map<String, String>) = samples.forEach { (rule, function) ->
        write("src/main/kotlin/sample/$rule.kt", "package sample\n\ninternal class $rule {\n    $function\n}\n")
    }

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

    private fun findings(result: BuildResult): Set<Pair<String, String>> =
        Regex("""(\w+)\.kt:\d+:\d+ .*\[(CaughtExceptionLogging|ForbiddenSuppress/Waiver|MoneyAsBinaryFloat|VarInProduction)]""")
            .findAll(result.output).map { it.groupValues[1] to it.groupValues[2] }.toSet()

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

    private fun build(vararg arguments: String, alwaysRuns: Map<String, String> = alwaysRuns(arguments)): BuildResult =
        consumer(alwaysRuns).succeeds(*arguments)

    private fun alwaysRuns(arguments: Array<out String>): Map<String, String> {
        if ("--dry-run" in arguments) return emptyMap()
        val lints = "check" in arguments || "test" in arguments || arguments.any { "ktlint" in it }
        return (if (lints) editorConfigCheck else emptyMap()) +
            if ("check" in arguments) KotlinJvmPluginTest.ALWAYS_RUNS else emptyMap()
    }

    private fun buildAndFail(message: String, vararg arguments: String): BuildResult = consumer().fails(message, *arguments)

    private fun consumer(alwaysRuns: Map<String, String> = emptyMap()) =
        ConsumerBuild(projectDir, alwaysRuns = alwaysRuns, daemonArguments = null)

    private companion object {
        val editorConfigCheck = mapOf("checkEditorConfig" to "It reads .editorconfig files that Gradle does not track.")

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

        val frameworkRules =
            """
            conventions:
              RouteDispatcherShape:
                active: true
                routeFunctionSuffix: 'Module'
              SealedResultError:
                active: true
                resultType: 'fixture.Reply'
                resultTypes: ['fixture.Outcome']
              SilentQueryParam:
                active: true
                excludes: ['**/Fixture.kt']
                queryParserFunction: 'fixture.intParam'
                queryParserFunctions: ['fixture.longParam']
              TransactorInWithContext:
                active: true
                transactionType: 'fixture.Transactor'
            """.trimIndent() + "\n"

        @BeforeAll
        @JvmStatic
        fun checkOutPlugins() {
            val checkouts = ProducerCheckout(checkoutDir)
            checkout = checkouts.clone(checkouts.tagged("0.1.0"), "0.1.0", checkoutDir.resolve("gradle-conventions"))
        }
    }
}
