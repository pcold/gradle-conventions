package conventions

import org.gradle.api.Plugin
import org.gradle.api.Project

abstract class ConventionPlugin : Plugin<Project> {
    final override fun apply(project: Project) {
        JdkFloor.requireAtLeast()
        applyConvention(project)
    }

    protected abstract fun applyConvention(project: Project)
}
