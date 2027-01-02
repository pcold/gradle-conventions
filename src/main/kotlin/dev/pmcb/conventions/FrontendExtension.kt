package dev.pmcb.conventions

import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.provider.SetProperty
import org.gradle.api.tasks.Nested

interface FrontendExtension {
    val nodeVersion: Property<String>
    val nodeExecutable: Property<String>
    val directory: DirectoryProperty
    val installArgs: ListProperty<String>
    val installInputs: ConfigurableFileCollection
    val sourceDirs: ConfigurableFileCollection
    val extraInputs: ConfigurableFileCollection
    val ignoredFiles: SetProperty<String>
    val outputDir: DirectoryProperty
    val resourcePath: Property<String>
    val lcovReport: RegularFileProperty
    val additionalTestOutputs: ConfigurableFileCollection

    @get:Nested val build: FrontendScript
    @get:Nested val test: FrontendScript
    @get:Nested val lint: FrontendScript
    @get:Nested val formatCheck: FrontendScript
}

interface FrontendScript {
    val script: Property<String>
    val inputs: ConfigurableFileCollection
}
