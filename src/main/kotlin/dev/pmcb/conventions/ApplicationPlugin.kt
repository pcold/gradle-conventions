package dev.pmcb.conventions

import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.api.file.DuplicatesStrategy
import org.gradle.api.plugins.BasePluginExtension
import org.gradle.api.plugins.ExtensionAware
import org.gradle.api.plugins.JavaApplication
import org.gradle.api.provider.Provider
import org.gradle.api.tasks.JavaExec
import org.gradle.api.tasks.bundling.Jar
import org.gradle.kotlin.dsl.withGroovyBuilder

class ApplicationPlugin : ConventionPlugin() {
    override fun applyConvention(project: Project) {
        project.pluginManager.apply("application")
        applyRequired(project, SHADOW_PLUGIN)
        val settings = project.extensions.create("applicationConventions", ApplicationConventionsExtension::class.java, project)
        settings.fatJarTask.convention(SHADOW_JAR)
        settings.checkFatJarEnabled.convention(true)
        settings.zip64.convention(true)
        settings.mergeServiceFiles.convention(true)
        settings.developmentPropertiesFile.convention("dev.properties")
        settings.emptyPropertyBehavior.convention(EmptyPropertyBehavior.IGNORE)
        project.extensions.getByType(JavaApplication::class.java).mainClass.apply {
            set(settings.mainClass)
            disallowChanges()
        }
        configureArchives(project, settings)
        project.tasks.named("check").configure {
            dependsOn(project.provider { if (settings.checkFatJarEnabled.get()) listOf(fatJarTask(settings)) else emptyList() })
        }
        project.tasks.named("run", JavaExec::class.java).configure { settings.loadDevelopmentEnvironment(this) }
    }

    private fun configureArchives(project: Project, settings: ApplicationConventionsExtension) {
        val fileName = archiveFileName(project, settings)
        val shadowJarType = project.plugins.getPlugin(SHADOW_PLUGIN).javaClass.classLoader
            .loadClass("com.github.jengelman.gradle.plugins.shadow.tasks.ShadowJar").asSubclass(Jar::class.java)
        val mainClass = settings.mainClass
        val module = project.displayName
        project.tasks.named(SHADOW_JAR, shadowJarType).configure {
            archiveFileName.set(fileName)
            doFirst {
                if (!mainClass.isPresent) throw GradleException("Set mainClass in applicationConventions of $module.")
            }
        }
        project.afterEvaluate {
            settings.zip64.finalizeValue()
            settings.mergeServiceFiles.finalizeValue()
            if (!settings.mergeServiceFiles.get() && pluginManager.hasPlugin(KTOR_PLUGIN)) {
                throw GradleException("The $KTOR_PLUGIN plugin always merges service files, so mergeServiceFiles must stay enabled.")
            }
            tasks.withType(shadowJarType).configureEach { configureArchive(this, settings) }
        }
        project.pluginManager.withPlugin(KTOR_PLUGIN) {
            val fatJar = (project.extensions.getByName("ktor") as ExtensionAware).extensions.getByName("fatJar")
            mapOf("archiveFileName" to fileName, "allowZip64" to settings.zip64).forEach { (name, value) ->
                propertyOf<Any>(fatJar, name).apply {
                    set(value)
                    disallowChanges()
                }
            }
        }
    }

    private fun configureArchive(task: Jar, settings: ApplicationConventionsExtension) {
        task.isZip64 = settings.zip64.get()
        if (settings.mergeServiceFiles.get()) {
            task.filesMatching("META-INF/services/**") { duplicatesStrategy = DuplicatesStrategy.INCLUDE }
            task.withGroovyBuilder { "mergeServiceFiles"() }
        }
    }

    private fun archiveFileName(project: Project, settings: ApplicationConventionsExtension): Provider<String> {
        val defaultBaseName = project.extensions.getByType(BasePluginExtension::class.java).archivesName
        return project.provider {
            val exact = settings.archiveFileName.orNull
            if (exact != null && settings.archiveBaseName.isPresent) {
                throw GradleException("Set archiveFileName or archiveBaseName in applicationConventions, not both.")
            }
            val version = project.version.toString().takeUnless { it.isEmpty() || it == Project.DEFAULT_VERSION }
            exact ?: listOfNotNull(settings.archiveBaseName.orElse(defaultBaseName).get(), version, "all").joinToString("-", postfix = ".jar")
        }
    }

    private fun fatJarTask(settings: ApplicationConventionsExtension): String = settings.fatJarTask.get().also {
        if (it != SHADOW_JAR && it != KTOR_FAT_JAR) {
            throw GradleException("fatJarTask must be $SHADOW_JAR or $KTOR_FAT_JAR, but it is '$it'.")
        }
    }

    private companion object {
        const val SHADOW_PLUGIN = "com.gradleup.shadow"
        const val KTOR_PLUGIN = "io.ktor.plugin"
        const val SHADOW_JAR = "shadowJar"
        const val KTOR_FAT_JAR = "buildFatJar"
    }
}
