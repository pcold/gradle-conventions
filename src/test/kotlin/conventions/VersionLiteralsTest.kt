package conventions

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class VersionLiteralsTest {
    @Test
    fun findsEveryInlineVersionForm() {
        val dollar = "$"
        listOf(
            """"com.example:lib:1.0"""",
            """'com.example:lib:1.0:tests@jar'""",
            """"com.example:lib:v3-rev1"""",
            """"com.example:lib:latest.release"""",
            """"com.example:lib:[1.0,2.0)"""",
            """"com.example:lib:[1.0, 2.0)"""",
            """"com.example:lib:[ 1.0, 2.0 )"""",
            """"com.example:lib:(,1.0], [1.2,)"""",
            """"com.example:lib:[1.0, 2.0)!!1.5"""",
            """"com.example:lib-${dollar}name:1.0"""",
            """"com.example:lib:${dollar}libVersion"""",
            """"com.example:lib:$dollar{property("libVersion")}"""",
            """id("com.example.tool") version "1.0"""",
            """id("com.example.tool").version("1.0")""",
            """id 'com.example.tool' version '1.0'""",
            """kotlin("jvm") version "1.0"""",
            """alias(libs.plugins.tool) version "1.0"""",
            """id(libs.plugins.tool.get().pluginId) version "1.0"""",
            """kotlin("stdlib", "1.0")""",
            """kotlin("reflect", version = "1.0")""",
            """kotlin(module = "reflect", version = "1.0")""",
            """version("lib", "1.0")""",
            """library("lib", "com.example", "lib").version("1.0")""",
            """version { strictly("1.0") }""",
            """version { strictly("[1.0,2.0)"); prefer("1.5") }""",
            """useVersion("1.0")""",
            """group: 'com.example', name: 'lib', version: '1.0'""",
            """group = "com.example", name = "lib", version = "1.0"""",
            """testImplementation("com.example", "lib", "1.0")""",
            """testImplementation("com.example", "lib", version = "1.0")""",
        ).forEach { literal -> assertEquals(listOf(literal), find("prefix($literal)\n"), literal) }
    }

    @Test
    fun ignoresCodeWithoutDependencyOrPluginVersions() {
        val dollar = "$"
        listOf(
            """implementation(libs.example.lib)""",
            """implementation("com.example:lib")""",
            """implementation("com.example:lib:$dollar{libs.versions.lib.get()}")""",
            """implementation("com.example:lib:$dollar{libs.findVersion("lib").get()}")""",
            """implementation("com.example:lib:$dollar{rootProject.libs.versions.lib.get()}")""",
            """implementation("com.example:lib:$dollar{catalogs.named("libs").findVersion("lib").get()}")""",
            """implementation(kotlin("stdlib"))""",
            """println("com.example:lib:[none, given]")""",
            """id("com.example.tool")""",
            "id(\"com.example.tool\")\nversion \"1.0\"",
            """version = "1.0"""",
            """// implementation("com.example:lib:1.0")""",
            """/* id("com.example.tool") version "1.0" */""",
            """url = uri("https://example.com:8443/v1")""",
            """ports("127.0.0.1:5432:5432")""",
            """url = "jdbc:postgresql://db1:5432/app"""",
            """dependsOn(":app:api:compileJava17")""",
        ).forEach { code -> assertEquals(emptyList<String>(), find("$code\n"), code) }
    }

    @Test
    fun keepsCodeAfterCommentMarkersInsideStrings() {
        val code = """maven("https://example.com"); implementation("com.example:lib:1.0")"""
        assertEquals(listOf("\"com.example:lib:1.0\""), find(code))
    }

    @Test
    fun allowsOnlyThePinnedSharedVersion() {
        val dollar = "$"
        listOf<(String) -> String>(
            { """id("conventions.settings") version "$it"""" },
            { """"conventions:gradle-conventions:$it"""" },
            { """version("gradle-conventions", "$it")""" },
        ).forEach { shared ->
            assertEquals(emptyList<String>(), find(shared("0.1.0")))
            assertEquals(emptyList<String>(), find(shared("${dollar}pin")))
            assertEquals(listOf(shared("0.2.0")), find(shared("0.2.0")))
        }
        assertEquals(listOf("\"com.example:lib:0.1.0\""), find("\"com.example:lib:0.1.0\""))
    }

    @Test
    fun scansLongStringsAndArguments() {
        val long = "x".repeat(200_000)
        assertEquals(listOf("\"com.example:lib:1.0\""), find("text(\"$long\")\nadd(\"com.example:lib:1.0\")\n"))
    }

    private fun find(script: String): List<String> = VersionLiterals.find(script, setOf("0.1.0"))
}
