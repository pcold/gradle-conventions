package dev.pmcb.conventions.rules

import dev.detekt.test.TestConfig
import dev.detekt.test.lintWithContext
import dev.detekt.test.utils.createEnvironment
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class FullyQualifiedReferenceTest {
    @Test
    fun reportsReferenceThroughPackageOnce() {
        listOf(
            "fun probe() = java.util.UUID.randomUUID()",
            "fun probe() = java.util.UUID(0L, 0L)",
            "val probe: java.util.UUID? = null",
            "val probe: List<java.util.UUID> = emptyList()",
            "fun java.util.UUID.probe() = Unit",
            "val probe = java.util.UUID::class",
            "val probe = java.util.UUID::randomUUID",
            "fun probe(value: Any) = value is java.util.UUID",
        ).forEach { assertEquals(listOf("UUID"), reported(it), it) }
    }

    @Test
    fun reportsFunctionsAnnotationsSupertypesAndNestedClasses() {
        val code =
            """
            @kotlin.Deprecated("gone")
            class Probe : java.io.Serializable {
                fun run(entry: java.util.Map.Entry<Int, Int>) = kotlin.collections.listOf(entry)
            }
            """.trimIndent()
        assertEquals(setOf("Deprecated", "Serializable", "Map", "listOf"), reported(code).toSet())
        assertEquals(4, reported(code).size)
    }

    @Test
    fun acceptsImportsAliasesAndDocumentation() {
        val code =
            """
            package sample.probe

            import java.util.Date
            import java.sql.Date as SqlDate

            /** Not [java.util.UUID]. */
            fun probe(date: Date, sql: SqlDate) = date.time - sql.time
            """.trimIndent()
        assertEquals(emptyList<String>(), reported(code))
    }

    @Test
    fun acceptsChainsOffValuesAndClasses() {
        val code =
            """
            import java.util.Map

            class Holder(val util: String)

            fun probe(java: Holder, entry: Map.Entry<Int, Int>) = java.util.length + Int.MAX_VALUE + entry.key
            """.trimIndent()
        assertEquals(emptyList<String>(), reported(code))
    }

    @Test
    fun acceptsOnlyAllowedReferences() {
        val code = "fun probe(sql: java.sql.Date, date: java.util.Date) = java.sql.Date(date.time) == sql"
        assertEquals(listOf("Date"), reported(code, "java.sql.Date"))
        assertEquals(emptyList<String>(), reported(code, "java.sql.Date", "java.util.Date"))
        assertEquals(3, reported(code, "Date", "java.sql").size)
        val nested = "fun probe(entry: java.util.Map.Entry<Int, Int>) = entry.key"
        assertEquals(listOf("Map"), reported(nested))
        assertEquals(emptyList<String>(), reported(nested, "java.util.Map"))
    }

    @Test
    fun honorsSuppression() {
        assertEquals(emptyList<String>(), reported("@Suppress(\"FullyQualifiedReference\")\nval probe: java.util.UUID? = null"))
    }

    private fun reported(code: String, vararg allowed: String): List<String> =
        FullyQualifiedReference(TestConfig("allowedReferences" to allowed.toList()))
            .lintWithContext(createEnvironment(), code)
            .map { it.message.removeSuffix(ADVICE).trim('`') }

    private companion object {
        const val ADVICE = " is written with its package; import it, with `import … as` where two short names collide"
    }
}
