package dev.pmcb.conventions

import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.UntrackedTask
import java.io.File
import java.nio.file.Files

@UntrackedTask(because = "It reads and writes git configuration that Gradle does not track.")
abstract class InstallGitHooksTask : DefaultTask() {
    @get:Internal abstract val rootDirectory: DirectoryProperty
    @get:Input abstract val projectPath: Property<String>
    @get:Input abstract val hooksDirectory: Property<String>

    @TaskAction
    fun install() {
        val start = rootDirectory.get().asFile
        val top = Git.run(start, "rev-parse", "--show-toplevel")
        if (top.code != 0 || top.output.isBlank()) return
        val root = File(top.output.trim())
        val relative = hooksDirectory.get()
        val hook = root.toPath().resolve(relative).resolve("pre-push")
        val prefix = Git.run(start, "rev-parse", "--show-prefix").output.trim().trimEnd('/')
        val desired = hookScript(prefix, projectPath.get())
        Files.createDirectories(hook.parent)
        if (!Files.isRegularFile(hook)) {
            Files.write(hook, desired)
        } else if (!Files.readAllBytes(hook).contentEquals(desired)) {
            logger.warn("installGitHooks: leaving existing $relative/pre-push unchanged")
        }
        if (Files.isRegularFile(hook) && Files.readAllBytes(hook).contentEquals(desired) && !Files.isExecutable(hook)) {
            hook.toFile().setExecutable(true, false)
        }
        val current = Git.run(root, "config", "--get", "core.hooksPath")
        val configured = current.output.trim()
        if (current.code == 0 && configured == relative) return
        if (current.code == 0 && configured.isNotEmpty()) {
            logger.warn("installGitHooks: leaving core.hooksPath=$configured unchanged")
            return
        }
        if (hasCustomHooks(root)) {
            logger.warn("installGitHooks: leaving existing .git/hooks unchanged")
            return
        }
        Git.require(root, "config", "--local", "core.hooksPath", relative)
    }

    private fun hookScript(prefix: String, projectPath: String): ByteArray {
        val wrapper = if (prefix.isEmpty()) "\$root" else "\$root/$prefix"
        val gradle = if (projectPath.isEmpty()) "./gradlew check" else "./gradlew -p $projectPath check"
        return """
            |#!/bin/sh
            |root=${'$'}(git rev-parse --show-toplevel) || exit 1
            |cd "$wrapper" || exit 1
            |exec $gradle
            |
        """.trimMargin().toByteArray()
    }

    private fun hasCustomHooks(root: File): Boolean {
        val gitDirValue = Git.require(root, "rev-parse", "--git-common-dir").trim()
        val gitDir = File(gitDirValue).let { if (it.isAbsolute) it else File(root, gitDirValue) }
        val hooks = File(gitDir, "hooks")
        return hooks.listFiles()?.any { it.isFile && !it.name.endsWith(".sample") } == true
    }
}
