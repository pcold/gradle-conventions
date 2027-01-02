package dev.pmcb.conventions

import dev.detekt.test.utils.compileContentForTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import kotlin.random.Random

class KotlinHeaderTest {
    private val skipped = listOf(
        "\n",
        "\r\n",
        "// package wrong.line /* \"\n",
        "/* package wrong.block */",
        "/* Covers src/**/*.kt in this package only. */",
        "/* outer /* package wrong.inner */ package wrong.outer */",
        "/** it's \"quoted\n * package wrong.doc\n * https://example.com/a */",
        "/**/",
        "/***/",
        "@file:Suppress(\"package wrong.text\", \"/*\", \"\\\" package wrong.escape\")\n",
        "@file:Suppress(\"\"\"\npackage wrong.raw \" /* \"\"\")\n",
    )
    private val declarations = listOf(
        "package sample.app\n",
        "package sample.`in`.app;",
        "package sample.`two words`// package wrong.tail\n",
        "package  sample . app/* package wrong.tail */\n",
        "package größe\r\n",
        "",
    )
    private val bodies = listOf(
        "",
        "val quote = '\"'\nval raw = \"\"\"\npackage wrong.body\n\"\"\"\n",
        "val escaped = '\\''\nfun `package wrong name`() = \"package wrong.body\"\n",
    )

    @Test
    fun findsTheSamePackageAsTheKotlinParser() {
        val random = Random(1)
        repeat(3000) {
            val prefix = List(random.nextInt(5)) { skipped.random(random) }.joinToString("")
            val text = prefix + declarations.random(random) + bodies.random(random)
            val expected = compileContentForTest(text).packageFqName.pathSegments().map { it.asString() }
            assertEquals(expected, KotlinHeader.packageSegments(text), text)
            assertEquals(expected, KotlinHeader.packageSegments("\uFEFF$text"), text)
        }
    }

    @Test
    fun readsLongLiteralsAndComments() {
        val long = "/*" + " *\n".repeat(100_000) + "*/ @file:Suppress(\"" + "\\n".repeat(100_000) + "\")\n"
        assertEquals(listOf("sample"), KotlinHeader.packageSegments("${long}package sample\n"))
    }
}
