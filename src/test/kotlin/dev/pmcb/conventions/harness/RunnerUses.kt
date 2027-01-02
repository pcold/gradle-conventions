package dev.pmcb.conventions.harness

import org.gradle.testkit.runner.BuildResult
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.extension
import kotlin.io.path.invariantSeparatorsPathString
import kotlin.io.path.readBytes
import kotlin.io.path.relativeTo

object RunnerUses {
    private val runner = BuildResult::class.java.packageName.replace('.', '/') + "/GradleRunner"
    private val harness = ConsumerBuild::class.java.name.replace('.', '/')

    fun outsideHarness(classDirs: List<Path>): List<String> =
        all(classDirs).filterNot { it == "$harness.class" || it.startsWith("$harness$") }

    fun all(classDirs: List<Path>): List<String> = classDirs.flatMap { root ->
        Files.walk(root).use { paths ->
            paths.filter { it.extension == "class" && runner in it.readBytes().toString(Charsets.ISO_8859_1) }
                .map { it.relativeTo(root).invariantSeparatorsPathString }
                .toList()
        }
    }

    fun compiledClassDirs(): List<Path> = System.getProperty("java.class.path")
        .split(File.pathSeparator)
        .map { Path.of(it) }
        .filter { Files.isDirectory(it) }
}
