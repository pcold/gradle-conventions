package dev.pmcb.conventions

import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.provider.Property

abstract class BuildIdExtension {
    abstract val resourcePath: Property<String>
    abstract val idLength: Property<Int>
    abstract val additionalInputs: ConfigurableFileCollection
}
