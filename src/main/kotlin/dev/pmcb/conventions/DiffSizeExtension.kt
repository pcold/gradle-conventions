package dev.pmcb.conventions

import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property

abstract class DiffSizeExtension {
    abstract val baseRef: Property<String>
    abstract val cap: Property<Int>
    abstract val planSize: Property<Int>
    abstract val testGlobs: ListProperty<String>
    abstract val exceptionFile: RegularFileProperty
    abstract val exceptionEnvironment: Property<String>
    abstract val hooksDirectory: Property<String>
}
