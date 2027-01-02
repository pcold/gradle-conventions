package dev.pmcb.conventions

import org.gradle.api.Project
import org.gradle.api.provider.SetProperty
import org.gradle.kotlin.dsl.typeOf

object GeneratedPackages {
    private const val EXTENSION = "generatedPackages"

    @Suppress("UNCHECKED_CAST")
    fun of(project: Project): SetProperty<String> {
        val registered = project.extensions.findByName(EXTENSION) as SetProperty<String>?
        return registered ?: project.objects.setProperty(String::class.java)
            .also { project.extensions.add(typeOf<SetProperty<String>>(), EXTENSION, it) }
    }
}
