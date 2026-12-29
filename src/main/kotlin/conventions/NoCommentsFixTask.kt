package conventions

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Classpath
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.UntrackedTask
import org.gradle.api.tasks.options.Option
import org.gradle.process.ExecOperations
import java.io.File
import javax.inject.Inject

@UntrackedTask(because = "It rewrites the sources it reads.")
abstract class NoCommentsFixTask @Inject constructor(private val execOperations: ExecOperations) : DefaultTask() {
    @get:Classpath abstract val classpath: ConfigurableFileCollection
    @get:Internal abstract val rules: RegularFileProperty
    @get:Internal abstract val config: RegularFileProperty
    @get:Internal abstract val source: DirectoryProperty
    @get:Internal abstract val projectDirectory: DirectoryProperty
    @get:Internal abstract val baseline: RegularFileProperty
    @get:Internal abstract val report: RegularFileProperty

    @get:Input
    @get:Option(option = "preview", description = "Lists the comments and writes the report, but changes no source or baseline.")
    abstract val preview: Property<Boolean>

    @TaskAction
    fun fix() {
        writeReport()
        if (preview.get()) {
            detekt(config.get().asFile, listOf("--fail-on-severity", "never"), setOf(CLEAN))
            return
        }
        val recorded = baseline.get().asFile
        val shrink = if (recorded.exists()) listOf("--baseline", recorded.path, "--create-baseline") else emptyList()
        detekt(config.get().asFile, listOf("--auto-correct") + shrink, setOf(CLEAN))
    }

    private fun writeReport() {
        val todos = temporaryDir.resolve("todos.yml")
        todos.writeBytes(javaClass.getResourceAsStream("/conventions/no-comments-todos.yml")!!.use { it.readBytes() })
        val found = temporaryDir.resolve("todos.md")
        val options = listOf("--base-path", projectDirectory.get().asFile.path, "--report", "markdown:${found.path}")
        if (detekt(todos, options, setOf(CLEAN, FINDINGS)) == CLEAN) {
            logger.lifecycle("No TODO, FIXME, HACK or workaround comments found.")
            return
        }
        found.copyTo(report.get().asFile, overwrite = true)
        logger.lifecycle("Wrote the TODO, FIXME, HACK and workaround comments to ${report.get().asFile}.")
    }

    private fun detekt(config: File, options: List<String>, expected: Set<Int>): Int {
        val exit = execOperations.javaexec {
            classpath(this@NoCommentsFixTask.classpath)
            mainClass.set("dev.detekt.cli.Main")
            args(detektArguments(source.get().asFile, config, rules.get().asFile) + options)
            isIgnoreExitValue = true
        }.exitValue
        if (exit !in expected) throw GradleException("detekt failed with exit code $exit; see its output above.")
        return exit
    }

    private companion object {
        const val CLEAN = 0
        const val FINDINGS = 2
    }
}

internal fun detektArguments(source: File, config: File, rules: File): List<String> = listOf(
    "--input", source.absolutePath,
    "--config", config.absolutePath,
    "--disable-default-rulesets",
    "--plugins", rules.absolutePath,
)
