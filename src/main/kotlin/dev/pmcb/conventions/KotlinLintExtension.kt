package dev.pmcb.conventions

import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.model.ObjectFactory
import org.gradle.api.provider.MapProperty
import org.gradle.api.provider.Property
import org.gradle.api.provider.SetProperty
import javax.inject.Inject

abstract class KotlinLintExtension @Inject constructor(private val objects: ObjectFactory) {
    abstract val analyzedSourceSets: SetProperty<String>
    abstract val testSourceSets: SetProperty<String>
    abstract val generatedDirectories: ConfigurableFileCollection
    abstract val additionalLintClasspath: ConfigurableFileCollection
    abstract val detektJvmTarget: Property<String>
    abstract val detektConfig: ConfigurableFileCollection
    abstract val enableKtorRules: Property<Boolean>
    abstract val enableJooqRules: Property<Boolean>
    abstract val baseline: RegularFileProperty
    abstract val moneyTokenResources: ConfigurableFileCollection
    abstract val formattingOverrides: MapProperty<String, String>
    abstract val testDependsOnDetekt: Property<Boolean>
    abstract val testDependsOnKtlint: Property<Boolean>

    internal val additionalSources = mutableMapOf<String, ConfigurableFileCollection>()

    fun additionalSources(sourceSet: String): ConfigurableFileCollection =
        additionalSources.getOrPut(sourceSet) { objects.fileCollection() }
}
