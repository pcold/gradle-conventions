package dev.pmcb.conventions

import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.io.path.exists

class KotlinLintRulesTest : KotlinLintFixture() {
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
    fun failsCheckOnEachSharedRuleAndAcceptsTheAlternative() {
        writeModule(plugins = "id(\"dev.pmcb.conventions.no-comments\")")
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
                "FullyQualifiedReference" to "fun sample(): UUID = UUID.randomUUID()",
                "ListIndexing" to "fun sample(ids: List<Int>): Int? = ids.getOrNull(0)",
                "NonLocalReturn" to "fun sample(ids: List<Int>): List<Int> = ids.map { if (it > 1) return@map it else 0 }",
                "PositionalBoolean" to "fun sample(on: Boolean): Boolean = on && sample(on = false)",
                "ThrowingCast" to "fun sample(id: Any): Int? = id as? Int",
                "TypeEncodedName" to "fun sample(ids: List<Int>): Int = ids.size",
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
              FullyQualifiedReference:
                allowedReferences: ['java.util.UUID']
              ListIndexing:
                active: false
              NonLocalReturn:
                excludes: ['**/src/main/**']
              PositionalBoolean:
                excludes: ['**/Other.kt']
              ThrowingCast:
                active: false
              TypeEncodedName:
                excludes: ['**/TypeEncodedName.kt']
            """.trimIndent() + "\n",
        )
        writeModule("kotlinLint { detektConfig.from(\"detekt.yml\") }\n")
        val output = buildAndFail("[PositionalBoolean]", "detekt").output
        assertEquals(listOf("PositionalBoolean"), violations.keys.filter { output.contains("[$it]") }, output)
    }

    @Test
    fun enforcesCastsInTestsAndReportsAdditionalWords() {
        write("src/main/kotlin/sample/Due.kt", kotlinClass("Due", "fun sample(dueLong: Long): Long = dueLong"))
        write("src/test/kotlin/sample/Cast.kt", kotlinClass("Cast", "fun sample(id: Any): Int = id as Int"))
        writeModule("kotlinLint { detektConfig.from(\"detekt.yml\") }\n")
        val options = "conventions:\n  ThrowingCast:\n    excludes: []\n  TypeEncodedName:\n    additionalSuffixes: ['long=kotlin.Long']\n"
        write("detekt.yml", options)
        val failed = buildAndFail("[ThrowingCast]", "detekt", "--continue")
        assertEquals(setOf("Cast" to "ThrowingCast", "Due" to "TypeEncodedName"), findings(failed), failed.output)

        write("detekt.yml", options.replace("kotlin.Long", "Long"))
        buildAndFail("TypeEncodedName needs `word` or `word=qualified.Type`, not `long=Long`.", "detektMain")
        write("detekt.yml", "conventions:\n  TypeEncodedName:\n    active: false\n")
        build("detekt")
    }

    @Test
    fun exemptsTestSourceSetsInAnyLayout() {
        val layout = "sourceSets.create(\"acceptance\") { kotlin.setSrcDirs(listOf(\"specs\")) }\n"
        val indexing = "internal fun first(ids: List<Int>): Int = ids[0]\n"
        write("src/test/kotlin/sample/Unit.kt", "package sample\n\n$indexing")
        val swallowing = "fun run(): Int =\n        try {\n            1\n        } catch (_: IllegalStateException) {\n            0\n        }"
        val casting = "internal var count: Int = 0\n\n    fun cast(id: Any): Int = id as Int"
        write("specs/sample/Acceptance.kt", kotlinClass("Acceptance", "$casting\n\n    $swallowing") + "\n$indexing")
        writeModule(layout)
        val undeclared = buildAndFail("[ListIndexing]", "detekt", "--continue")
        assertEquals(TaskOutcome.SUCCESS, undeclared.task(":detektTest")!!.outcome, undeclared.output)
        val exempt = listOf("CaughtExceptionLogging", "ThrowingCast", "VarInProduction").map { "Acceptance" to it }.toSet()
        assertEquals(exempt, findings(undeclared), undeclared.output)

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
                id("dev.pmcb.conventions.kotlin-jvm")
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
        val imports = if (": UUID" in function) "import java.util.UUID\n\n" else ""
        write("src/main/kotlin/sample/$rule.kt", "package sample\n\n${imports}internal class $rule {\n    $function\n}\n")
    }
}
