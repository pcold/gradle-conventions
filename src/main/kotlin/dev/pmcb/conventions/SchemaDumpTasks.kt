package dev.pmcb.conventions

import com.github.difflib.DiffUtils
import com.github.difflib.UnifiedDiffUtils
import com.github.difflib.algorithm.myers.MyersDiffWithLinearSpace
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.work.DisableCachingByDefault
import java.io.File

@DisableCachingByDefault(because = "It only copies a file.")
abstract class UpdateSchemaDumpTask : DefaultTask() {
    @get:InputFile @get:PathSensitive(PathSensitivity.NONE) abstract val generatedDump: RegularFileProperty
    @get:OutputFile abstract val trackedDump: RegularFileProperty

    @TaskAction
    fun update() {
        generatedDump.get().asFile.copyTo(trackedDump.get().asFile, overwrite = true)
    }
}

@DisableCachingByDefault(because = "It only compares two files.")
abstract class CheckSchemaDumpTask : DefaultTask() {
    @get:InputFile @get:PathSensitive(PathSensitivity.NONE) abstract val generatedDump: RegularFileProperty
    @get:InputFiles @get:PathSensitive(PathSensitivity.NONE) abstract val trackedDump: RegularFileProperty
    @get:Input abstract val diffLimit: Property<Int>
    @get:Input abstract val updateCommand: Property<String>

    @TaskAction
    fun check() {
        val file = trackedDump.get().asFile
        val remedy = "Run ${updateCommand.get()} and commit the file."
        if (!file.isFile) throw GradleException("The schema dump $file is missing. $remedy")
        val tracked = lines(file)
        val generated = lines(generatedDump.get().asFile)
        if (tracked == generated) return
        val patch = DiffUtils.diff(tracked, generated, MyersDiffWithLinearSpace.factory().create(), null)
        val diff = UnifiedDiffUtils.generateUnifiedDiff("tracked", "generated", tracked, patch, CONTEXT_LINES).drop(FILE_HEADER_LINES)
        val shown = diff.take(diffLimit.get())
        val hidden = listOf("... and ${diff.size - shown.size} more lines").filter { shown.size < diff.size }
        throw GradleException(
            "The schema dump $file does not match the migrations. $remedy\n" +
                "- marks a line only in the file, + a line only in the migrated schema:\n" + (shown + hidden).joinToString("\n"),
        )
    }

    private fun lines(file: File): List<String> = file.readText().replace("\r\n", "\n").split("\n")

    private companion object {
        const val CONTEXT_LINES = 3
        const val FILE_HEADER_LINES = 2
    }
}
