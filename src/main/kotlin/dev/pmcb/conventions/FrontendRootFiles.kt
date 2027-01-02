package dev.pmcb.conventions

import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.SetProperty
import org.gradle.api.provider.ValueSource
import org.gradle.api.provider.ValueSourceParameters
import java.io.File

internal abstract class FrontendRootFiles : ValueSource<List<File>, FrontendRootFiles.Parameters> {
    interface Parameters : ValueSourceParameters {
        val directory: DirectoryProperty
        val ignoredFiles: SetProperty<String>
    }

    override fun obtain(): List<File> {
        val ignored = parameters.ignoredFiles.get()
        return parameters.directory.get().asFile.listFiles().orEmpty()
            .filter { it.isFile && it.name !in ignored && it.extension !in setOf("info", "tsbuildinfo") }
            .sorted()
    }
}
