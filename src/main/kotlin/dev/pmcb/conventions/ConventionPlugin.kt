package dev.pmcb.conventions

import org.gradle.api.Plugin
import org.gradle.api.Project

abstract class ConventionPlugin : Plugin<Project> {
    final override fun apply(project: Project) {
        JdkFloor.requireAtLeast()
        VersionPin.requireMatchingTag(project)
        SharedCatalog.requireMatchingVersion(project)
        applyConvention(project)
    }

    protected abstract fun applyConvention(project: Project)
}
