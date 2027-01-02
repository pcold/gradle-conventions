package dev.pmcb.conventions

import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.api.initialization.resolve.RepositoriesMode
import org.gradle.api.internal.GradleInternal
import org.gradle.api.plugins.JavaPluginExtension
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.jvm.toolchain.JavaLanguageVersion
import org.gradle.kotlin.dsl.withGroovyBuilder
import java.lang.module.ModuleDescriptor.Version

class KotlinJvmPlugin : ConventionPlugin() {
    override fun applyConvention(project: Project) {
        applyRequired(project, "org.jetbrains.kotlin.jvm")
        val extension = project.extensions.create("kotlinJvm", KotlinJvmExtension::class.java, project)
        extension.javaVersion.convention(25)
        extension.languageVersion.convention("2.3")
        extension.apiVersion.convention(extension.languageVersion)
        extension.contextParameters.convention(false)
        extension.daemonHeapFloor.convention("2g")
        extension.daemonHeapCheckEnabled.convention(
            project.providers.gradleProperty("daemonHeapCheckEnabled").map { it.toBooleanStrict() }.orElse(true),
        )
        addRepository(project)
        project.dependencies.add("api", project.files(SharedCatalog.result))
        configureCompiler(project, extension)
        DaemonHeapCheck.require(project, extension)
    }

    private fun addRepository(project: Project) {
        val shared = (project.gradle as GradleInternal).settings.dependencyResolutionManagement
        if (shared.repositories.isEmpty() && shared.repositoriesMode.get() == RepositoriesMode.PREFER_PROJECT) {
            project.repositories.mavenCentral()
        }
    }

    private fun configureCompiler(project: Project, extension: KotlinJvmExtension) {
        project.extensions.getByType(JavaPluginExtension::class.java).toolchain.languageVersion
            .set(extension.javaVersion.map(JavaLanguageVersion::of))
        val options = project.extensions.getByName("kotlin").withGroovyBuilder { getProperty("compilerOptions") }!!
        option<Property<Any>>(options, "jvmTarget").set(
            extension.javaVersion.map { constant(options, "JvmTarget", if (it == 8) "JVM_1_8" else "JVM_$it") },
        )
        listOf("languageVersion" to extension.languageVersion, "apiVersion" to extension.apiVersion).forEach { (name, version) ->
            option<Property<Any>>(options, name).set(
                version.map { constant(options, "KotlinVersion", "KOTLIN_${it.replace('.', '_')}") },
            )
        }
        option<ListProperty<String>>(options, "freeCompilerArgs").addAll(
            project.provider {
                val experimental = Version.parse(extension.languageVersion.get()) < Version.parse("2.4")
                val context = if (extension.contextParameters.get() && experimental) listOf("-Xcontext-parameters") else emptyList()
                defaultFlags + context + extension.compilerFlags.get() - extension.disabledCompilerFlags.get()
            },
        )
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T> option(options: Any, name: String): T = options.withGroovyBuilder { getProperty(name) } as T

    private fun constant(options: Any, type: String, name: String): Any =
        options.javaClass.classLoader.loadClass("org.jetbrains.kotlin.gradle.dsl.$type").enumConstants
            .firstOrNull { (it as Enum<*>).name == name }
            ?: throw GradleException("The applied Kotlin plugin does not support $type $name.")

    private companion object {
        val defaultFlags = listOf("-Xjsr305=strict", "-Xconsistent-data-class-copy-visibility")
    }
}
