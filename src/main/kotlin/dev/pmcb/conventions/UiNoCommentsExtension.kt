package dev.pmcb.conventions

import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property

abstract class UiNoCommentsExtension {
    abstract val directory: DirectoryProperty
    abstract val nodeExecutable: Property<String>
    abstract val generated: ListProperty<String>
}
