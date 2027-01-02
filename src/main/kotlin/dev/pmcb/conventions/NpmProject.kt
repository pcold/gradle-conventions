package dev.pmcb.conventions

import org.gradle.api.Named
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.provider.SetProperty

interface NpmProject : Named {
    val directory: DirectoryProperty
    val taskPrefix: Property<String>
    val installArgs: ListProperty<String>
    val installInputs: ConfigurableFileCollection
    val scripts: ListProperty<String>
    val sourcePatterns: SetProperty<String>
    val excludePatterns: SetProperty<String>
    val nodeVersion: Property<String>
}
