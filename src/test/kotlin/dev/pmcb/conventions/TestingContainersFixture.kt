package dev.pmcb.conventions

import org.gradle.testkit.runner.BuildResult
import org.junit.jupiter.api.Assertions.assertTrue
import kotlin.io.path.writeText

abstract class TestingContainersFixture : TestingFixture() {
    protected fun launchOnce(environment: Map<String, String> = emptyMap()): BuildResult =
        buildOnce("test", "--rerun", "launch", "-PtestForks=1", environment = environment)

    protected fun assertContainerSettings(prefix: String, result: BuildResult, docker: String = "null null null null") {
        val variable = prefix.ifEmpty { null }
        assertTrue(result.output.contains("image ${prefix}postgres:18"), result.output)
        assertTrue(result.output.contains("test $variable $docker"), result.output)
        assertTrue(result.output.contains("launch $variable $docker"), result.output)
    }

    protected fun writeContainerModule(settings: String) {
        writeModule("testConventions {\n$settings\n}")
        projectDir.resolve("build.gradle.kts").let { it.writeText("import dev.pmcb.conventions.TestcontainersMirrorMode\n" + it.toFile().readText()) }
        write("src/main/kotlin/Launch.kt", launch)
        write(
            "src/test/kotlin/ImageSpec.kt",
            """
            package sample
            import io.kotest.core.spec.style.FunSpec
            import org.testcontainers.utility.DockerImageName
            import org.testcontainers.utility.ImageNameSubstitutor
            class ImageSpec : FunSpec({
                test("resolves the image") {
                    val image = ImageNameSubstitutor.instance().apply(DockerImageName.parse("postgres:18"))
                    println("image " + image.asCanonicalNameString())
                    report("test")
                }
            })
            """,
        )
    }
}
