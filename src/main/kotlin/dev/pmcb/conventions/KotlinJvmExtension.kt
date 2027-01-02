package dev.pmcb.conventions

import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.api.plugins.UnknownPluginException
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.provider.SetProperty
import org.gradle.kotlin.dsl.withGroovyBuilder
import javax.inject.Inject

abstract class KotlinJvmExtension @Inject constructor(private val project: Project) {
    abstract val javaVersion: Property<Int>
    abstract val languageVersion: Property<String>
    abstract val apiVersion: Property<String>
    abstract val contextParameters: Property<Boolean>
    abstract val compilerFlags: ListProperty<String>
    abstract val disabledCompilerFlags: SetProperty<String>
    abstract val daemonHeapFloor: Property<String>
    abstract val daemonHeapCheckEnabled: Property<Boolean>

    fun explicitApi() {
        project.extensions.getByName("kotlin").withGroovyBuilder { "explicitApi"() }
    }

    fun serialization() {
        applyRequired(project, "org.jetbrains.kotlin.plugin.serialization")
    }
}

internal fun applyRequired(project: Project, id: String) {
    try {
        project.pluginManager.apply(id)
    } catch (missing: UnknownPluginException) {
        throw GradleException("Add the $id plugin with a version to the plugins block of ${project.displayName}.", missing)
    }
}
