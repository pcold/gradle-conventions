package dev.pmcb.conventions

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import dev.pmcb.conventions.harness.ConsumerBuild
import dev.pmcb.conventions.harness.catalogVersion
import dev.pmcb.conventions.matrix.SERVICE_DEPENDENCIES
import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path
import java.util.jar.JarFile
import kotlin.io.path.createDirectories
import kotlin.io.path.deleteExisting
import kotlin.io.path.readBytes
import kotlin.io.path.readText

class ContainerImagePluginTest : ApplicationFixture() {
    private val tar: Path by lazy { projectDir.resolve("app/build/container-image/image.tar") }

    @Test
    fun packagesKtorApplicationWithMergedServices() {
        writeImageProject(
            plugins = "alias(conventions.plugins.kotlin.jvm)\nalias(conventions.plugins.ktor)\n$PLUGINS",
            settings = "fatJarTask = \"buildFatJar\"",
            extra = SERVICE_DEPENDENCIES,
            image = "mainClass = \"sample.ServerKt\"",
        )
        write(
            "app/src/main/kotlin/sample/Server.kt",
            """
            package sample
            import io.ktor.server.engine.embeddedServer
            import io.ktor.server.netty.Netty
            fun main() {
                embeddedServer(Netty, port = 8080) {}.start(wait = true)
            }
            """,
        )
        build("check")
        val image = Image(tar)
        assertEquals(listOf("java", "-XX:MaxRAMPercentage=50.0", "-cp", "/app/app.jar", "sample.ServerKt"), image.entrypoint)
        assertEquals(setOf("8080/tcp"), image.ports)
        assertEquals("/app", image.config["WorkingDir"].asString)
        assertFalse(image.config.has("Cmd"))
        assertEquals(listOf("PATH=/opt/java/bin"), image.config.getAsJsonArray("Env").strings())
        JarFile(image.jar.toFile()).use { jar ->
            val plugins = jar.getInputStream(jar.getJarEntry("META-INF/services/org.flywaydb.core.extensibility.Plugin")).reader().readLines()
            assertTrue("org.flywaydb.database.postgresql.PostgreSQLDatabaseType" in plugins, "$plugins")
            assertTrue(plugins.any { it.startsWith("org.flywaydb.core.") }, "$plugins")
            assertTrue(jar.getJarEntry("META-INF/services/java.sql.Driver") != null)
            assertTrue(jar.getJarEntry("sample/ServerKt.class") != null)
        }
    }

    @Test
    fun buildsSameImageFromSameInputs() {
        writeImageProject()
        build("buildContainerImage")
        val first = Image(tar).id to TestRegistry.digest(tar.readBytes())
        consumer().succeedsFromClean("buildContainerImage")
        assertEquals(first, Image(tar).id to TestRegistry.digest(tar.readBytes()))
        writeImageProject(settings = "archiveFileName = \"renamed.jar\"")
        build("buildContainerImage")
        assertEquals(first, Image(tar).id to TestRegistry.digest(tar.readBytes()))
        writeImageProject(image = "$MAIN_CLASS\nport = 9090")
        build("buildContainerImage")
        assertFalse(first.first == Image(tar).id)
    }

    @Test
    fun restoresImageFromBuildCache() {
        writeImageProject()
        val cached = ConsumerBuild(projectDir, injectPlugins = true, buildCache = true)
        cached.succeedsOnce("buildContainerImage")
        val result = cached.succeedsOnce("clean", "buildContainerImage")
        assertEquals(TaskOutcome.FROM_CACHE, result.task(":app:buildContainerImage")!!.outcome)
    }

    @Test
    fun appliesCustomSettings() {
        val digest = TestRegistry.baseImage.substringAfter('@')
        writeImageProject(
            image = """
                mainClass = "sample.Main\${'$'}Nested"
                baseImage = "${TestRegistry.address}/sample/jre:25@$digest"
                port = 65535
                jvmFlags.add("-Dsample.name=two words")
            """,
        )
        write("app/src/main/java/sample/Main.java", mainSource.trimIndent().trimEnd().removeSuffix("}") + "    public static class Nested {}\n}")
        build("buildContainerImage")
        val image = Image(tar)
        assertEquals(
            listOf("java", "-XX:MaxRAMPercentage=50.0", "-Dsample.name=two words", "-cp", "/app/app.jar", "sample.Main\$Nested"),
            image.entrypoint,
        )
        assertEquals(setOf("65535/tcp"), image.ports)
        assertEquals(services, serviceLines(image.jar))
    }

    @Test
    fun acceptsEmptyJvmFlagsAndMainClassOfApplication() {
        writeImageProject(settings = MAIN_CLASS, image = "jvmFlags = emptyList()")
        build("buildContainerImage")
        assertEquals(listOf("java", "-cp", "/app/app.jar", "sample.Main"), Image(tar).entrypoint)
    }

    @Test
    fun defaultsToPinnedTemurin() {
        writeImageProject(baseImage = "", extra = "tasks.named(\"describe\") { val base = containerImage.baseImage; doLast { println(base.get()) } }")
        assertTrue(Regex("(?m)^eclipse-temurin:25-jre-alpine@sha256:[0-9a-f]{64}$").containsMatchIn(build("describe").output))
    }

    @Test
    fun requiresBaseImageForJavaNewerThanDefault() {
        val target = "java { targetCompatibility = JavaVersion.VERSION_26 }"
        listOf("java { toolchain { languageVersion = JavaLanguageVersion.of(26) } }", target).forEach {
            writeImageProject(baseImage = "", extra = it)
            assertFails("Set baseImage in the containerImage block, because its default runs Java 25 and the module targets Java 26.", "help")
        }
        writeImageProject(extra = target)
        build("help")
    }

    @Test
    fun raisesJibDependenciesToSecurityFloors() {
        writeImageProject(
            extra = "tasks.named(\"describe\") { val jib: FileCollection = configurations[\"containerImageJib\"]; doLast { println(jib.map { it.name }) } }",
        )
        val output = build("describe").output
        val jackson = catalogVersion("jackson")
        listOf("guava-${catalogVersion("guava")}.jar", "jackson-core-$jackson.jar", "jackson-databind-$jackson.jar").forEach {
            assertTrue(it in output, output)
        }
    }

    @Test
    fun failsWithoutMainClass() {
        listOf("", "mainClass = \" \"").forEach {
            writeImageProject(image = it)
            assertFails("Set mainClass in the containerImage block.", "help")
        }
    }

    @Test
    fun failsWhenJarHasNoMainClass() {
        writeImageProject(image = "mainClass = \"sample.Renamed\"")
        assertFails("The fat JAR has no class sample.Renamed. Correct mainClass.", "buildContainerImage")
    }

    @Test
    fun failsForBaseImageWithoutDigest() {
        listOf("", "eclipse-temurin:25-jre", "eclipse-temurin@sha256:abc", "Jre@$ZEROS", "Team/jre@$ZEROS", "registry.example/Jre@$ZEROS").forEach {
            writeImageProject(baseImage = it, image = "$MAIN_CLASS\nbaseImage = \"$it\"")
            assertFails("baseImage must be <name>@sha256:<64 hex digits>, but it is '$it'", "help")
        }
    }

    @Test
    fun failsForPortOutOfRange() {
        listOf(0, 65536).forEach {
            writeImageProject(image = "$MAIN_CLASS\nport = $it")
            assertFails("port must be between 1 and 65535, but it is $it", "help")
        }
    }

    @Test
    fun failsForBlankJvmFlag() {
        writeImageProject(image = "$MAIN_CLASS\njvmFlags.add(\"\")")
        assertFails("jvmFlags has a blank entry", "help")
    }

    @Test
    fun failsForImageNameThatIsNotRegistryPath() {
        listOf("", "app", "team/app", "registry.example/app:1", "registry.example/app@$ZEROS", "registry.example/App", "registry.example/app/").forEach {
            writeImageProject(image = "$MAIN_CLASS\nimageName = \"$it\"")
            assertFails("imageName must be <registry>/<path> without a tag or digest, but it is '$it'", "help")
        }
    }

    @Test
    fun failsWithoutMergedServices() {
        writeImageProject(settings = "mergeServiceFiles = false")
        assertFails("mergeServiceFiles must stay enabled in applicationConventions", "help")
    }

    @Test
    fun failsOfflineWithoutCachedBaseImage() {
        val base = "registry.example/jre@$ZEROS"
        writeImageProject(baseImage = base)
        assertFails("Cannot run Jib in offline mode; $base not found in local Jib cache", "buildContainerImage")
    }

    @Test
    fun pushesCommitAndLatestTags() {
        val name = "${TestRegistry.address}/sample-project/apps/web"
        writeImageProject(image = "$MAIN_CLASS\nimageName = \"$name\"")
        commitProject()
        consumer(alwaysRuns = mapOf("pushContainerImage" to "It changes a registry, not a file."))
            .succeeds("buildContainerImage", "pushContainerImage")
        val commit = Git.require(projectDir.toFile(), "rev-parse", "HEAD").trim()
        val pushed = JsonParser.parseString(TestRegistry.manifest(name, commit)).asJsonObject
        assertEquals(TestRegistry.manifest(name, commit), TestRegistry.manifest(name, "latest"))
        assertEquals(Image(tar).id, pushed.getAsJsonObject("config")["digest"].asString)
    }

    @Test
    fun acceptsNestedRegistryPathButDoesNotPushOffline() {
        writeImageProject(image = "$MAIN_CLASS\nimageName = \"eu-1.registry.example/sample-project/apps/my_web-app\"")
        commitProject()
        build("buildContainerImage")
        assertFails("Cannot build to a container registry in offline mode", "pushContainerImage")
    }

    @Test
    fun failsToPushWithoutImageNameOrCommit() {
        writeImageProject()
        assertFails("property 'imageName' doesn't have a configured value", "pushContainerImage")
        writeImageProject(image = "$MAIN_CLASS\nimageName = \"${TestRegistry.address}/sample/uncommitted\"")
        assertFails("not a git repository", "pushContainerImage")
    }

    @Test
    fun failsToPushUncommittedChanges() {
        val name = "${TestRegistry.address}/sample/changed"
        writeImageProject(image = "$MAIN_CLASS\nimageName = \"$name\"")
        commitProject()
        write("app/src/main/resources/untracked.txt", "untracked")
        assertFails("?? app/src/main/resources/untracked.txt", "pushContainerImage")
        projectDir.resolve("app/src/main/resources/untracked.txt").deleteExisting()
        write("app/src/main/resources/META-INF/services/sample.Greeter", "sample.Main\n\n")
        assertFails(" M app/src/main/resources/META-INF/services/sample.Greeter", "pushContainerImage")
        assertEquals(null, TestRegistry.manifest(name, "latest"))
    }

    @Test
    fun reachesLocalRegistriesOffline() {
        val base = TestRegistry.publishBase("sample/offline")
        writeImageProject(baseImage = base)
        ConsumerBuild(projectDir, injectPlugins = true, offline = true).succeedsOnce("buildContainerImage")
        assertEquals(listOf("PATH=/opt/java/bin"), Image(tar).config.getAsJsonArray("Env").strings())
    }

    @Test
    fun buildsImagesOfSeveralModulesInParallel() {
        val base = TestRegistry.publishBase("sample/parallel")
        writeImageProject(baseImage = base)
        listOf("Alpha", "Beta").forEach { name ->
            write(
                "${name.lowercase()}/build.gradle.kts",
                "plugins {\n`java-library`\n$PLUGINS\n}\ndependencies { api(project(\":api\")) }\n" +
                    "containerImage {\nmainClass = \"sample.$name\"\nbaseImage = \"$base\"\n}",
            )
        }
        build("buildContainerImage", "--parallel")
        listOf("app" to "Main", "alpha" to "Alpha", "beta" to "Beta").forEach { (module, name) ->
            assertEquals("sample.$name", Image(projectDir.resolve("$module/build/container-image/image.tar")).entrypoint.last())
        }
    }

    private fun commitProject() {
        write(".gitignore", "build/\n.gradle/\n.kotlin/")
        ProducerCheckout(tempDir.resolve("git").createDirectories()).commitAndTag(projectDir, "consumer")
    }

    private fun writeImageProject(
        plugins: String = PLUGINS,
        settings: String = "",
        image: String = MAIN_CLASS,
        baseImage: String = TestRegistry.baseImage,
        extra: String = "",
    ) {
        val base = if (baseImage.isEmpty()) "" else "baseImage = \"$baseImage\""
        writeProject(plugins, settings, "containerImage {\n$base\n$image\n}\n$extra", mainClass = "")
    }

    private fun JsonArray.strings() = map { it.asString }

    private inner class Image(tar: Path) {
        private val files = extract(tar)
        private val manifest = JsonParser.parseString(files.resolve("manifest.json").readText()).asJsonArray.single().asJsonObject
        val id = TestRegistry.digest(files.resolve("config.json").readBytes())
        val config: JsonObject =
            JsonParser.parseString(files.resolve("config.json").readText()).asJsonObject.getAsJsonObject("config")
        val entrypoint = config.getAsJsonArray("Entrypoint").strings()
        val ports: Set<String> = config.getAsJsonObject("ExposedPorts").keySet()
        val jar: Path by lazy { extract(files.resolve(manifest.getAsJsonArray("Layers").last().asString)).resolve("app/app.jar") }

        private fun extract(archive: Path): Path {
            val target = Files.createTempDirectory(tempDir, "image")
            val process = ProcessBuilder("tar", "-xf", archive.toString(), "-C", target.toString()).inheritIO().start()
            assertEquals(0, process.waitFor())
            return target
        }
    }

    private companion object {
        const val PLUGINS = "alias(conventions.plugins.shadow)\nid(\"dev.pmcb.conventions.container-image\")"
        val ZEROS = "sha256:" + "0".repeat(64)
        const val MAIN_CLASS = "mainClass = \"sample.Main\""
    }
}
