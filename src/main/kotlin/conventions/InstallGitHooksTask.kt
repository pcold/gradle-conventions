package conventions

import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.TaskAction
import java.nio.file.Files

abstract class InstallGitHooksTask : DefaultTask() {
    @get:Internal abstract val projectDirectory: DirectoryProperty
    @get:Input abstract val hooksDirectory: Property<String>

    init {
        outputs.upToDateWhen { false }
    }

    @TaskAction
    fun install() {
        val top = Git.run(projectDirectory.get().asFile, "rev-parse", "--show-toplevel")
        if (top.code != 0 || top.output.isBlank()) return
        val root = java.io.File(top.output.trim())
        val relative = hooksDirectory.get()
        val hook = root.toPath().resolve(relative).resolve("pre-push")
        val desired = javaClass.classLoader.getResourceAsStream("conventions/hooks/pre-push")!!.use { it.readBytes() }
        Files.createDirectories(hook.parent)
        if (!Files.isRegularFile(hook) || !Files.readAllBytes(hook).contentEquals(desired)) {
            Files.write(hook, desired)
        }
        if (!Files.isExecutable(hook)) {
            hook.toFile().setExecutable(true, false)
        }
        val current = Git.run(root, "config", "--local", "--get", "core.hooksPath")
        if (current.code != 0 || current.output.trim() != relative) {
            Git.require(root, "config", "--local", "core.hooksPath", relative)
        }
    }
}
