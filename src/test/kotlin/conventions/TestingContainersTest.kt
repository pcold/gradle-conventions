package conventions

import org.gradle.testkit.runner.BuildResult
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.io.path.createDirectories
import kotlin.io.path.writeText

class TestingContainersTest : TestingFixture() {
    @Test
    fun appliesContainerSettingsToTestsAndJavaExec() {
        writeContainerModule("testcontainersPostgresEnabled = true")
        val actions = mapOf("GITHUB_ACTIONS" to "true")
        val blank = actions + ("TESTCONTAINERS_HUB_IMAGE_NAME_PREFIX" to "")
        assertContainerSettings("mirror.gcr.io/", build("test", "--rerun", "launch", environment = blank))
        assertContainerSettings("mirror.gcr.io/", buildOnce("test", "--rerun", "launch", environment = actions))
        assertContainerSettings("", buildOnce("test", "--rerun", "launch"))
        val inherited = actions + ("TESTCONTAINERS_HUB_IMAGE_NAME_PREFIX" to "inherited.example/")
        assertContainerSettings("inherited.example/", buildOnce("test", "--rerun", "launch", environment = inherited))

        val socket = home.resolve("Library/Containers/com.docker.docker/Data/docker.raw.sock")
        socket.parent.createDirectories()
        socket.writeText("")
        assertContainerSettings("", buildOnce("test", "--rerun", "launch"), "unix://$socket 1.44 true 1.44")

        val remote = mapOf("DOCKER_HOST" to "tcp://docker.example:2375")
        assertContainerSettings("", buildOnce("test", "--rerun", "launch", environment = remote), "tcp://docker.example:2375 null null null")

        val prefix = "testcontainersImagePrefix = \"registry.example/hub/\""
        writeContainerModule("testcontainersPostgresEnabled = true\n$prefix\ntestcontainersMirrorMode = TestcontainersMirrorMode.ALWAYS")
        assertContainerSettings("registry.example/hub/", buildOnce("test", "--rerun", "launch"), "unix://$socket 1.44 true 1.44")
        writeContainerModule("testcontainersPostgresEnabled = true\ntestcontainersMirrorMode = TestcontainersMirrorMode.NEVER")
        assertContainerSettings("", buildOnce("test", "--rerun", "launch", environment = actions), "unix://$socket 1.44 true 1.44")
    }

    @Test
    fun addsContainerDependenciesOnlyOnRequest() {
        writeModule()
        val plain = build("modules", environment = mapOf("GITHUB_ACTIONS" to "true")).output
        assertTrue(plain.contains("module io.kotest:kotest-runner-junit5-jvm:"), plain)
        assertFalse(plain.contains("testcontainers") || plain.contains("com.github.docker-java"), plain)

        writeModule("testConventions { testcontainersEnabled = true }")
        val containers = build("modules").output
        assertTrue(containers.contains("module io.kotest.extensions:kotest-extensions-testcontainers:"), containers)
        assertFalse(containers.contains("kafka") || containers.contains("testcontainers-postgresql"), containers)
        assertFalse(Regex("module org\\.testcontainers:\\S+:1\\.").containsMatchIn(containers), containers)

        writeModule("testConventions { testcontainersPostgresEnabled = true }")
        val postgres = build("modules").output
        assertTrue(postgres.contains("module org.testcontainers:testcontainers-postgresql:2."), postgres)
        assertFalse(Regex("module org\\.testcontainers:\\S+:1\\.").containsMatchIn(postgres), postgres)
    }

    private fun assertContainerSettings(prefix: String, result: BuildResult, docker: String = "null null null null") {
        val variable = prefix.ifEmpty { null }
        assertTrue(result.output.contains("image ${prefix}postgres:18"), result.output)
        assertTrue(result.output.contains("test $variable $docker"), result.output)
        assertTrue(result.output.contains("launch $variable $docker"), result.output)
    }

    private fun writeContainerModule(settings: String) {
        writeModule("testConventions {\n$settings\n}")
        projectDir.resolve("build.gradle.kts").let { it.writeText("import conventions.TestcontainersMirrorMode\n" + it.toFile().readText()) }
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
