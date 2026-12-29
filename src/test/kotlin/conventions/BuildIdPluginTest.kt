package conventions

import org.gradle.testkit.runner.GradleRunner
import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.FileTime
import java.util.jar.JarEntry
import java.util.jar.JarFile
import java.util.jar.JarOutputStream
import kotlin.io.path.createDirectories
import kotlin.io.path.readText
import kotlin.io.path.writeText

class BuildIdPluginTest {
    @TempDir
    lateinit var tempDir: Path

    @Test
    fun sameIdentifierFromTwoCheckoutPaths() {
        val first = writeProject(tempDir.resolve("checkout-a/project"), withDependency = true)
        val second = writeProject(tempDir.resolve("other/deep/checkout-b/project"), withDependency = true)
        writeDependencyJar(first.resolve("libs/dep.jar"), "shared")
        Files.copy(first.resolve("libs/dep.jar"), second.resolve("libs").createDirectories().resolve("dep.jar"))
        first.resolve("extra.txt").writeText("shared\n")
        second.resolve("extra.txt").writeText("shared\n")
        first.resolve("src/main/resources").createDirectories().resolve("app.properties").writeText("name=sample\n")
        second.resolve("src/main/resources").createDirectories().resolve("app.properties").writeText("name=sample\n")
        first.resolve("build.gradle.kts").writeText(first.resolve("build.gradle.kts").readText() + additionalInputsBlock())
        second.resolve("build.gradle.kts").writeText(second.resolve("build.gradle.kts").readText() + additionalInputsBlock())
        val firstModified = Files.getLastModifiedTime(first.resolve("src/main/java/Sample.java"))
        Files.setLastModifiedTime(
            second.resolve("src/main/java/Sample.java"),
            FileTime.fromMillis(firstModified.toMillis() + 60_000),
        )
        Files.setLastModifiedTime(
            second.resolve("libs/dep.jar"),
            FileTime.fromMillis(firstModified.toMillis() + 120_000),
        )
        Files.setLastModifiedTime(
            second.resolve("extra.txt"),
            FileTime.fromMillis(firstModified.toMillis() + 180_000),
        )
        Files.setLastModifiedTime(
            second.resolve("src/main/resources/app.properties"),
            FileTime.fromMillis(firstModified.toMillis() + 240_000),
        )
        val firstId = buildAndReadId(first)
        val secondId = buildAndReadId(second)
        assertEquals(16, firstId.length)
        assertEquals(firstId, secondId)
    }

    @Test
    fun identifierChangesWhenAClassChanges() {
        val projectDir = writeProject(tempDir.resolve("class-change"))
        val before = buildAndReadId(projectDir)
        projectDir.resolve("src/main/java/Sample.java").writeText(
            """
            public class Sample {
                public static int value() { return 2; }
            }
            """.trimIndent() + "\n",
        )
        val after = buildAndReadId(projectDir)
        assertNotEquals(before, after)
    }

    @Test
    fun identifierChangesWhenARuntimeDependencyChanges() {
        val projectDir = writeProject(tempDir.resolve("dependency-change"), withDependency = true)
        writeDependencyJar(projectDir.resolve("libs/dep.jar"), "one")
        val before = buildAndReadId(projectDir)
        writeDependencyJar(projectDir.resolve("libs/dep.jar"), "two")
        val after = buildAndReadId(projectDir)
        assertNotEquals(before, after)
    }

    @Test
    fun identifierChangesWhenARuntimeDependencyIsRenamed() {
        val projectDir = writeProject(tempDir.resolve("dependency-rename"), withDependency = true)
        writeDependencyJar(projectDir.resolve("libs/dep.jar"), "shared")
        val before = buildAndReadId(projectDir)
        Files.move(projectDir.resolve("libs/dep.jar"), projectDir.resolve("libs/dep-renamed.jar"))
        projectDir.resolve("build.gradle.kts").writeText(
            """
            plugins {
                java
                id("conventions.build-id")
            }
            dependencies { implementation(files("libs/dep-renamed.jar")) }
            """.trimIndent() + "\n",
        )
        val after = buildAndReadId(projectDir)
        assertNotEquals(before, after)
    }

    @Test
    fun identifierChangesWhenAResourceChanges() {
        val projectDir = writeProject(tempDir.resolve("resource-change"))
        val resources = projectDir.resolve("src/main/resources").createDirectories()
        resources.resolve("app.properties").writeText("name=one\n")
        val before = buildAndReadId(projectDir)
        resources.resolve("app.properties").writeText("name=two\n")
        val after = buildAndReadId(projectDir)
        assertNotEquals(before, after)
    }

    @Test
    fun identifierChangesWhenAnAdditionalInputChanges() {
        val projectDir = writeProject(tempDir.resolve("additional-input"))
        projectDir.resolve("build.gradle.kts").writeText(
            """
            plugins {
                java
                id("conventions.build-id")
            }
            buildId {
                additionalInputs.from("extra.txt")
            }
            """.trimIndent() + "\n",
        )
        projectDir.resolve("extra.txt").writeText("one\n")
        val before = buildAndReadId(projectDir)
        projectDir.resolve("extra.txt").writeText("two\n")
        val after = buildAndReadId(projectDir)
        assertNotEquals(before, after)
    }

    @Test
    fun customResourcePathAndIdLengthAreHonored() {
        val projectDir = writeProject(tempDir.resolve("custom-options"))
        projectDir.resolve("build.gradle.kts").writeText(
            """
            plugins {
                java
                id("conventions.build-id")
            }
            buildId {
                resourcePath.set("meta/id.txt")
                idLength.set(8)
            }
            """.trimIndent() + "\n",
        )
        val result = runner(projectDir, "jar").build()
        assertEquals(TaskOutcome.SUCCESS, result.task(":jar")!!.outcome)
        val id = projectDir.resolve("build/generated/build-id/meta/id.txt").readText()
        assertEquals(8, id.length)
        val jar = Files.list(projectDir.resolve("build/libs")).use { paths ->
            paths.filter { it.fileName.toString().endsWith(".jar") }.findFirst().orElseThrow()
        }
        JarFile(jar.toFile()).use { packed ->
            val entry = packed.getJarEntry("meta/id.txt")
            assertTrue(entry != null)
            packed.getInputStream(entry).bufferedReader().use { reader ->
                assertEquals(id, reader.readText())
            }
        }
    }

    @Test
    fun changingResourcePathDropsThePreviousGeneratedFile() {
        val projectDir = writeProject(tempDir.resolve("resource-path-change"))
        val first = runner(projectDir, "jar").build()
        assertEquals(TaskOutcome.SUCCESS, first.task(":jar")!!.outcome)
        projectDir.resolve("build.gradle.kts").writeText(
            """
            plugins {
                java
                id("conventions.build-id")
            }
            buildId {
                resourcePath.set("meta/id.txt")
            }
            """.trimIndent() + "\n",
        )
        val second = runner(projectDir, "jar").build()
        assertEquals(TaskOutcome.SUCCESS, second.task(":jar")!!.outcome)
        val jar = Files.list(projectDir.resolve("build/libs")).use { paths ->
            paths.filter { it.fileName.toString().endsWith(".jar") }.findFirst().orElseThrow()
        }
        JarFile(jar.toFile()).use { packed ->
            assertTrue(packed.getJarEntry("meta/id.txt") != null)
            assertFalse(packed.getJarEntry("build-id.txt") != null)
        }
    }

    @Test
    fun rejectsIdLengthOutsideBounds() {
        val projectDir = writeProject(tempDir.resolve("id-length"))
        projectDir.resolve("build.gradle.kts").writeText(
            """
            plugins {
                java
                id("conventions.build-id")
            }
            buildId {
                idLength.set(0)
            }
            """.trimIndent() + "\n",
        )
        val result = runner(projectDir, "generateBuildId").buildAndFail()
        assertTrue(result.output.contains("idLength must be between 1 and 64."))
    }

    @Test
    fun identifierIsPackagedInMainResources() {
        val projectDir = writeProject(tempDir.resolve("packaged"))
        val result = runner(projectDir, "jar").build()
        assertEquals(TaskOutcome.SUCCESS, result.task(":jar")!!.outcome)
        val id = projectDir.resolve("build/generated/build-id/build-id.txt").readText()
        val jar = Files.list(projectDir.resolve("build/libs")).use { paths ->
            paths.filter { it.fileName.toString().endsWith(".jar") }.findFirst().orElseThrow()
        }
        JarFile(jar.toFile()).use { packed ->
            val entry = packed.getJarEntry("build-id.txt")
            assertTrue(entry != null)
            packed.getInputStream(entry).bufferedReader().use { reader ->
                assertEquals(id, reader.readText())
            }
        }
    }

    @Test
    fun identifierChangesWhenAFilteredResourceChanges() {
        val projectDir = writeProject(tempDir.resolve("filtered-resource"))
        projectDir.resolve("build.gradle.kts").writeText(
            """
            plugins {
                java
                id("conventions.build-id")
            }
            tasks.processResources {
                from("extra")
            }
            """.trimIndent() + "\n",
        )
        projectDir.resolve("extra").createDirectories().resolve("note.txt").writeText("one\n")
        val before = buildJarAndReadId(projectDir)
        assertEquals("one\n", readJarId(projectDir, "note.txt"))
        projectDir.resolve("extra/note.txt").writeText("two\n")
        val after = buildJarAndReadId(projectDir)
        assertEquals("two\n", readJarId(projectDir, "note.txt"))
        assertNotEquals(before, after)
    }

    @Test
    fun identifierChangesWhenAGeneratedMainOutputChanges() {
        val projectDir = writeProject(tempDir.resolve("generated-output"))
        projectDir.resolve("build.gradle.kts").writeText(
            """
            plugins {
                java
                id("conventions.build-id")
            }
            val generated = layout.buildDirectory.dir("generated/extra")
            val generateExtra = tasks.register<Copy>("generateExtra") {
                from("extra-src")
                into(generated)
            }
            sourceSets.named("main") {
                output.dir(mapOf("builtBy" to generateExtra), generated)
            }
            """.trimIndent() + "\n",
        )
        projectDir.resolve("extra-src").createDirectories().resolve("extra.txt").writeText("one\n")
        val before = buildJarAndReadId(projectDir)
        projectDir.resolve("extra-src/extra.txt").writeText("two\n")
        val after = buildJarAndReadId(projectDir)
        assertNotEquals(before, after)
    }

    @Test
    fun compileKotlinCanConsumeProcessedResources() {
        val projectDir = writeProject(tempDir.resolve("compile-consumes-resources"))
        projectDir.resolve("settings.gradle.kts").writeText(
            """
            pluginManagement {
                repositories {
                    gradlePluginPortal()
                    mavenCentral()
                }
            }
            rootProject.name = "sample"
            """.trimIndent() + "\n",
        )
        projectDir.resolve("build.gradle.kts").writeText(
            """
            plugins {
                kotlin("jvm") version "2.2.21"
                id("conventions.build-id")
            }
            repositories { mavenCentral() }
            tasks.named("compileKotlin") {
                inputs.files(tasks.named("processResources"))
            }
            """.trimIndent() + "\n",
        )
        Files.deleteIfExists(projectDir.resolve("src/main/java/Sample.java"))
        projectDir.resolve("src/main/kotlin").createDirectories().resolve("Sample.kt").writeText(
            """
            class Sample
            """.trimIndent() + "\n",
        )
        projectDir.resolve("src/main/resources").createDirectories()
            .resolve("app.properties")
            .writeText("name=sample\n")
        val result = runner(projectDir, "jar", "--configuration-cache").build()
        assertEquals(TaskOutcome.SUCCESS, result.task(":compileKotlin")!!.outcome)
        assertEquals(TaskOutcome.SUCCESS, result.task(":generateBuildId")!!.outcome)
        assertEquals(TaskOutcome.SUCCESS, result.task(":jar")!!.outcome)
        val jar = packagedJar(projectDir)
        JarFile(jar.toFile()).use { packed ->
            assertTrue(packed.getJarEntry("build-id.txt") != null)
            assertTrue(packed.getJarEntry("app.properties") != null)
        }
    }

    @Test
    fun identifierChangesWhenAProjectDependencyClassChanges() {
        val projectDir = tempDir.resolve("project-dependency")
        projectDir.createDirectories()
        projectDir.resolve("settings.gradle.kts").writeText(
            """
            rootProject.name = "sample"
            include("lib")
            """.trimIndent() + "\n",
        )
        projectDir.resolve("build.gradle.kts").writeText(
            """
            plugins {
                java
                id("conventions.build-id")
            }
            dependencies { implementation(project(":lib")) }
            """.trimIndent() + "\n",
        )
        projectDir.resolve("src/main/java").createDirectories().resolve("Sample.java").writeText(
            """
            public class Sample {
                public static int value() { return 1; }
            }
            """.trimIndent() + "\n",
        )
        val lib = projectDir.resolve("lib")
        lib.resolve("src/main/java").createDirectories().resolve("Lib.java").writeText(
            """
            public class Lib {
                public static int value() { return 1; }
            }
            """.trimIndent() + "\n",
        )
        lib.resolve("build.gradle.kts").writeText("plugins { java }\n")
        val before = buildJarAndReadId(projectDir)
        lib.resolve("src/main/java/Lib.java").writeText(
            """
            public class Lib {
                public static int value() { return 2; }
            }
            """.trimIndent() + "\n",
        )
        val after = buildJarAndReadId(projectDir)
        assertNotEquals(before, after)
    }

    @Test
    fun rejectsUnsafeResourcePath() {
        val parent = writeProject(tempDir.resolve("resource-path-parent"))
        parent.resolve("build.gradle.kts").writeText(
            """
            plugins {
                java
                id("conventions.build-id")
            }
            buildId {
                resourcePath.set("../x.txt")
            }
            """.trimIndent() + "\n",
        )
        val parentResult = runner(parent, "generateBuildId", "--configuration-cache").buildAndFail()
        assertTrue(parentResult.output.contains("resourcePath must be a relative path."))
        val absolute = writeProject(tempDir.resolve("resource-path-absolute"))
        absolute.resolve("build.gradle.kts").writeText(
            """
            plugins {
                java
                id("conventions.build-id")
            }
            buildId {
                resourcePath.set("/tmp/x.txt")
            }
            """.trimIndent() + "\n",
        )
        val absoluteResult = runner(absolute, "generateBuildId", "--configuration-cache").buildAndFail()
        assertTrue(absoluteResult.output.contains("resourcePath must be a relative path."))
    }

    @Test
    fun supportsConfigurationCache() {
        val projectDir = writeProject(tempDir.resolve("configuration-cache"))
        val first = runner(projectDir, "jar", "--configuration-cache").build()
        assertEquals(TaskOutcome.SUCCESS, first.task(":generateBuildId")!!.outcome)
        val firstId = projectDir.resolve("build/generated/build-id/build-id.txt").readText()
        val second = runner(projectDir, "jar", "--configuration-cache").build()
        assertEquals(TaskOutcome.UP_TO_DATE, second.task(":generateBuildId")!!.outcome)
        assertTrue(second.output.contains("Configuration cache entry reused."))
        assertEquals(firstId, projectDir.resolve("build/generated/build-id/build-id.txt").readText())
    }

    private fun buildAndReadId(projectDir: Path): String {
        val result = runner(projectDir, "generateBuildId").build()
        assertEquals(TaskOutcome.SUCCESS, result.task(":generateBuildId")!!.outcome)
        return projectDir.resolve("build/generated/build-id/build-id.txt").readText()
    }

    private fun buildJarAndReadId(projectDir: Path): String {
        runner(projectDir, "jar", "--configuration-cache").build()
        return readJarId(projectDir)
    }

    private fun readJarId(projectDir: Path, entry: String = "build-id.txt"): String {
        val jar = packagedJar(projectDir)
        JarFile(jar.toFile()).use { packed ->
            val jarEntry = packed.getJarEntry(entry)
            assertTrue(jarEntry != null)
            packed.getInputStream(jarEntry).bufferedReader().use { reader ->
                return reader.readText()
            }
        }
    }

    private fun packagedJar(projectDir: Path): Path =
        Files.list(projectDir.resolve("build/libs")).use { paths ->
            paths.filter { it.fileName.toString().endsWith(".jar") }.findFirst().orElseThrow()
        }

    private fun runner(projectDir: Path, vararg arguments: String): GradleRunner =
        GradleRunner.create()
            .withProjectDir(projectDir.toFile())
            .withPluginClasspath()
            .withArguments(*arguments)

    private fun writeProject(projectDir: Path, withDependency: Boolean = false): Path {
        projectDir.createDirectories()
        projectDir.resolve("settings.gradle.kts").writeText("rootProject.name = \"sample\"\n")
        val dependency = if (withDependency) {
            "dependencies { implementation(files(\"libs/dep.jar\")) }\n"
        } else {
            ""
        }
        projectDir.resolve("build.gradle.kts").writeText(
            """
            plugins {
                java
                id("conventions.build-id")
            }
            $dependency
            """.trimIndent() + "\n",
        )
        val sources = projectDir.resolve("src/main/java").createDirectories()
        sources.resolve("Sample.java").writeText(
            """
            public class Sample {
                public static int value() { return 1; }
            }
            """.trimIndent() + "\n",
        )
        return projectDir
    }

    private fun additionalInputsBlock(): String =
        """
        buildId {
            additionalInputs.from("extra.txt")
        }
        """.trimIndent() + "\n"

    private fun writeDependencyJar(jar: Path, contents: String) {
        jar.parent.createDirectories()
        JarOutputStream(Files.newOutputStream(jar)).use { output ->
            output.putNextEntry(JarEntry("dep.txt"))
            output.write(contents.toByteArray())
            output.closeEntry()
        }
    }
}
