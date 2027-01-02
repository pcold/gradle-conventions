package dev.pmcb.conventions

import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.api.artifacts.Dependency
import org.gradle.api.artifacts.ExternalModuleDependency
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.provider.SetProperty
import org.gradle.api.tasks.JavaExec
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.testing.Test
import org.gradle.api.tasks.testing.logging.TestExceptionFormat
import java.io.File
import java.net.URLClassLoader
import java.util.Properties
import kotlin.random.Random

interface TestConventionsExtension : TestcontainersSettings {
    val defaultTestForks: Property<Int>
    val testMaxHeapSize: Property<String>
    val testInputs: ConfigurableFileCollection
    val forwardedSystemProperties: SetProperty<String>
    val forwardedEnvironmentVariables: SetProperty<String>
    val sharedKotestConfigEnabled: Property<Boolean>
    val kotestExtensions: ListProperty<String>
    val testcontainersPostgresEnabled: Property<Boolean>
}

class TestingPlugin : ConventionPlugin() {
    override fun applyConvention(project: Project) {
        applyRequired(project, "org.jetbrains.kotlin.jvm")
        val settings = project.extensions.create("testConventions", TestConventionsExtension::class.java)
        settings.defaultTestForks.convention(2)
        settings.sharedKotestConfigEnabled.convention(true)
        settings.testcontainersPostgresEnabled.convention(false)
        Testcontainers.setDefaults(settings)
        settings.testcontainersEnabled.convention(settings.testcontainersPostgresEnabled)
        listOf(
            settings.defaultTestForks,
            settings.testMaxHeapSize,
            settings.forwardedSystemProperties,
            settings.forwardedEnvironmentVariables,
            settings.sharedKotestConfigEnabled,
            settings.kotestExtensions,
            settings.testcontainersPostgresEnabled,
        ).forEach { it.finalizeValueOnRead() }
        addDependencies(project, settings)
        project.tasks.withType(Test::class.java).configureEach {
            configureTest(project, this, settings)
            Testcontainers.configure(project, this, settings)
        }
        project.tasks.withType(JavaExec::class.java).configureEach { Testcontainers.configure(project, this, settings) }
    }

    private fun addDependencies(project: Project, settings: TestConventionsExtension) {
        val catalog = SharedCatalog.of(project)
        fun library(alias: String) = project.dependencies.create(catalog.findLibrary(alias).get().get()) as ExternalModuleDependency
        project.dependencies.add("testImplementation", catalog.findBundle("kotest").get())
        project.configurations.getByName("testImplementation").dependencies.addAllLater(
            project.provider {
                buildList<Dependency> {
                    if (settings.testcontainersEnabled.get()) {
                        add(
                            library("kotest-extensions-testcontainers")
                                .exclude(mapOf("group" to "org.testcontainers"))
                                .exclude(mapOf("group" to "org.apache.kafka", "module" to "kafka-clients")),
                        )
                        add(library("testcontainers-core"))
                        if (settings.testcontainersPostgresEnabled.get()) add(library("testcontainers-postgres"))
                    }
                }
            },
        )
        project.configurations.getByName("testRuntimeOnly").dependencies.addAllLater(
            settings.sharedKotestConfigEnabled.map { enabled ->
                if (enabled) listOf(project.dependencies.create(project.files(SharedCatalog.kotestConfig))) else emptyList()
            },
        )
    }

    private fun configureTest(project: Project, task: Test, settings: TestConventionsExtension) {
        val providers = project.providers
        task.useJUnitPlatform()
        task.maxParallelForks = providers.gradleProperty("testForks").map(::forkCount).orElse(settings.defaultTestForks).get()
        settings.testMaxHeapSize.orNull?.let { task.maxHeapSize = it }
        task.testLogging.exceptionFormat = TestExceptionFormat.FULL
        task.inputs.files(settings.testInputs).withPropertyName("testInputs").withPathSensitivity(PathSensitivity.RELATIVE)
        (kotestFilters + settings.forwardedSystemProperties.get()).forEach { name ->
            providers.systemProperty(name).orNull?.let { task.systemProperty(name, it) }
        }
        (settings.forwardedEnvironmentVariables.get() + SEED_VARIABLE).forEach { name ->
            val value = providers.environmentVariable(name).orNull ?: return@forEach
            task.inputs.property("environment.$name", value)
            task.environment(name, value)
        }
        settings.kotestExtensions.get().takeIf { it.isNotEmpty() }?.let {
            task.systemProperty("kotest.extensions", it.joinToString(","))
        }
        if (settings.sharedKotestConfigEnabled.get()) {
            task.systemProperty(CONFIG_PROPERTY, "dev.pmcb.conventions.kotest.SharedKotestConfig")
            task.systemProperty("kotest.framework.classpath.scanning.config.disable", "true")
            task.doFirst {
                requireSharedConfig((this as Test).classpath)
                shareSeed(this)
            }
        }
    }
}

private const val CONFIG_PROPERTY = "kotest.framework.config.fqn"
private const val SEED_VARIABLE = "KOTEST_ORDER_SEED"
private val kotestFilters = listOf("kotest.filter.specs", "kotest.filter.tests")

private fun forkCount(value: String): Int = value.toIntOrNull()?.takeIf { it > 0 }
    ?: throw GradleException("testForks must be a positive whole number, but it is '$value'.")

private fun requireSharedConfig(classpath: Iterable<File>) {
    URLClassLoader(classpath.map { it.toURI().toURL() }.toTypedArray(), null).use { loader ->
        val properties = Properties()
        loader.getResourceAsStream("kotest.properties")?.use(properties::load)
        if (properties.containsKey(CONFIG_PROPERTY)) {
            val source = loader.getResource("kotest.properties")
            throw GradleException("Remove $CONFIG_PROPERTY from $source or set sharedKotestConfigEnabled to false.")
        }
    }
}

private fun shareSeed(task: Test) {
    if (task.environment[SEED_VARIABLE]?.toString().isNullOrBlank()) task.environment(SEED_VARIABLE, Random.nextLong())
    task.logger.lifecycle("Replay the order of ${task.path} with $SEED_VARIABLE=${task.environment[SEED_VARIABLE]}.")
}
