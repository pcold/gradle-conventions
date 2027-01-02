package dev.pmcb.conventions

import com.google.gson.JsonElement
import com.google.gson.JsonParser
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.UntrackedTask
import org.gradle.process.ExecOperations
import java.io.File
import javax.inject.Inject

@UntrackedTask(because = "ESLint and its parser come from front-end dependencies that Gradle does not track.")
abstract class UiNoCommentsTask @Inject constructor(private val execOperations: ExecOperations) : DefaultTask() {
    @get:Internal abstract val directory: DirectoryProperty
    @get:Internal abstract val baseline: RegularFileProperty
    @get:Input abstract val nodeExecutable: Property<String>
    @get:Input abstract val generated: ListProperty<String>
    @get:Input abstract val updateBaseline: Property<Boolean>

    @TaskAction
    fun lint() {
        val recorded = baseline.get().asFile
        if (updateBaseline.get()) {
            runEslint("{}", "--suppress-all").copyTo(recorded, overwrite = true)
            return
        }
        runEslint(if (recorded.exists()) recorded.readText() else "{}")
        if (recorded.exists() && parse(runEslint("{}", "--suppress-all")) != parse(recorded)) {
            throw GradleException("$recorded lists files that are gone or no longer checked. To remove them, run uiNoCommentsBaseline.")
        }
    }

    private fun parse(file: File): JsonElement = JsonParser.parseString(file.readText())

    private fun runEslint(known: String, vararg options: String): File {
        val ui = directory.get().asFile
        val eslint = ui.resolve("node_modules/eslint/bin/eslint.js")
        if (!eslint.isFile) {
            throw GradleException("ESLint is not installed in $ui. Make $name depend on the task that installs it.")
        }
        val config = temporaryDir.resolve("eslint.config.mjs")
        config.writeBytes(javaClass.getResourceAsStream("/conventions/ui-no-comments.config.mjs")!!.use { it.readBytes() })
        val suppressions = temporaryDir.resolve("suppressions.json")
        suppressions.writeText(known)

        val result = execOperations.exec {
            workingDir = ui
            commandLine(nodeExecutable.get(), eslint.path, "**/*.{ts,tsx,mts,cts}")
            args("--no-inline-config", "--no-error-on-unmatched-pattern")
            args("--config", config.path, "--suppressions-location", suppressions.path)
            generated.get().forEach { args("--ignore-pattern", it) }
            args(*options)
            isIgnoreExitValue = true
        }
        if (result.exitValue != 0) {
            throw GradleException(
                "The front-end comment check failed; see the ESLint output above. Delete any comments it reports. " +
                    "If you deleted comments that the baseline lists, run uiNoCommentsBaseline.",
            )
        }
        return suppressions
    }
}
