package dev.pmcb.conventions

import org.gradle.api.file.RegularFile
import org.gradle.api.file.SourceDirectorySet
import org.gradle.api.model.ObjectFactory
import org.gradle.api.provider.MapProperty
import org.gradle.api.provider.Property
import javax.inject.Inject

abstract class DiffCoverageExtension @Inject constructor(objects: ObjectFactory) {
    abstract val baseRef: Property<String>
    abstract val minDiffCoverage: Property<Int>
    abstract val checkEnabled: Property<Boolean>
    abstract val kotlinReports: MapProperty<String, RegularFile>
    abstract val lcovReports: MapProperty<String, RegularFile>
    val kotlinSources: SourceDirectorySet = objects.sourceDirectorySet("kotlinSources", "Kotlin sources")
    val frontendSources: SourceDirectorySet = objects.sourceDirectorySet("frontendSources", "Front-end sources")
}
