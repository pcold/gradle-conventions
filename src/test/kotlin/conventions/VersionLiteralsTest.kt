package conventions

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.DynamicTest.dynamicTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestFactory
import java.nio.file.Path
import kotlin.io.path.readText

class VersionLiteralsTest {
    @TestFactory
    fun scansEveryFixture(): List<DynamicTest> {
        val fixtures = Path.of("src/test/resources/version-literals.txt").readText().split(Regex("(?m)^=== ")).drop(1)
        return fixtures.map { fixture ->
            val (header, body) = fixture.split("\n", limit = 2)
            val (dsl, name) = header.split(" ", limit = 2)
            check(dsl == "kotlin" || dsl == "groovy") { header }
            val (script, expected) = body.split(Regex("(?m)^---\n"), limit = 2)
            dynamicTest("$dsl: $name") {
                assertEquals(expected.lines().filter { it.isNotBlank() }, find(script, dsl == "kotlin"), script)
            }
        }
    }

    @Test
    fun scansLongStringsAndUnbalancedScripts() {
        val long = "x".repeat(200_000)
        assertEquals(listOf("\"com.example:lib:1.0\""), find("text(\"$long\")\nadd(\"com.example:lib:1.0\")\n"))
        val broken = listOf("\"", "\"\"\"", "/*", "`", "(", "}", "\"\${", "\"\\", "x =", "version = project.", "\"a:b:\" +", "+ \"a.b:c\"") +
            "force(\"\${``.group}:\${``.name}:\${``.version}\")"
        broken.forEach { assertEquals(emptyList<String>(), find(it), it) }
        assertEquals(listOf("npm(\"a\", [*])"), find("dependencies { npm(\"a\", [*]) }"))
    }

    @Test
    fun readmeSetupPasses() {
        val snippets = Regex("```kotlin\\n(.*?)```", RegexOption.DOT_MATCHES_ALL).findAll(Path.of("README.md").readText())
        assertEquals(listOf(emptyList<String>(), emptyList()), snippets.map { find(it.groupValues[1]) }.toList())
    }

    private fun find(script: String, kotlin: Boolean = true): List<String> =
        VersionLiterals(script, kotlin, setOf("0.1.0"), setOf("libs", "conventions")).find()
}
