package dev.pmcb.conventions

import org.ec4j.core.Cache.Caches
import org.ec4j.core.Resource.Resources
import org.ec4j.core.ResourcePropertiesService
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.provider.MapProperty
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.UntrackedTask

@UntrackedTask(because = "It reads every .editorconfig file above the sources")
abstract class CheckEditorConfigTask : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.ABSOLUTE)
    abstract val sources: ConfigurableFileCollection

    @get:Input
    abstract val formattingRules: MapProperty<String, String>

    @TaskAction
    fun check() {
        val editorConfig = ResourcePropertiesService.builder().cache(Caches.permanent()).build()
        val conflicts = sources.files.flatMap { source ->
            val properties = editorConfig.queryProperties(Resources.ofPath(source.toPath(), Charsets.UTF_8)).properties
            formattingRules.get().mapNotNull { (name, shared) ->
                properties[name]?.takeUnless { it.isUnset || it.sourceValue.equals(shared, ignoreCase = true) }
                    ?.let { "$name is ${it.sourceValue} instead of $shared" to source }
            }
        }
        if (conflicts.isNotEmpty()) {
            val lines = conflicts.distinctBy { it.first }.map { (conflict, source) -> "  $conflict for $source" }
            throw GradleException(
                "An .editorconfig file conflicts with the shared formatting rules. " +
                    "Remove the setting or change it in kotlinLint.formattingOverrides:\n" + lines.joinToString("\n"),
            )
        }
    }
}
