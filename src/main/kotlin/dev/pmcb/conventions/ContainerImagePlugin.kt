package dev.pmcb.conventions

import org.gradle.api.GradleException
import org.gradle.api.JavaVersion
import org.gradle.api.Project
import org.gradle.api.plugins.JavaPluginExtension
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.services.BuildService
import org.gradle.api.services.BuildServiceParameters
import org.gradle.api.tasks.bundling.Jar

interface ContainerImageExtension {
    val mainClass: Property<String>
    val baseImage: Property<String>
    val imageName: Property<String>
    val port: Property<Int>
    val jvmFlags: ListProperty<String>
}

internal abstract class JibCache : BuildService<BuildServiceParameters.None>

class ContainerImagePlugin : ConventionPlugin() {
    override fun applyConvention(project: Project) {
        project.pluginManager.apply("dev.pmcb.conventions.application")
        val application = project.extensions.getByType(ApplicationConventionsExtension::class.java)
        val settings = project.extensions.create("containerImage", ContainerImageExtension::class.java)
        application.mainClass.convention(settings.mainClass)
        settings.baseImage.convention(TEMURIN)
        settings.port.convention(8080)
        settings.jvmFlags.set(listOf("-XX:MaxRAMPercentage=50.0"))
        registerTasks(project, settings, application)
        project.afterEvaluate {
            val java = extensions.getByType(JavaPluginExtension::class.java).targetCompatibility
            val problems = problems(settings, application, java)
            if (problems.isNotEmpty()) throw GradleException("$displayName: ${problems.joinToString("\n")}")
        }
    }

    private fun registerTasks(project: Project, settings: ContainerImageExtension, application: ApplicationConventionsExtension) {
        val fatJar = project.tasks.named("shadowJar", Jar::class.java).flatMap { it.archiveFile }
        val jib = createJibClasspath(project)
        val cache = project.gradle.sharedServices.registerIfAbsent("jibCache", JibCache::class.java) { maxParallelUsages.set(1) }
        project.tasks.withType(ContainerImageTask::class.java).configureEach {
            usesService(cache)
            group = "build"
            jar.set(fatJar)
            mainClass.set(settings.mainClass.orElse(application.mainClass))
            baseImage.set(settings.baseImage)
            port.set(settings.port)
            jvmFlags.set(settings.jvmFlags)
            jibClasspath.from(jib)
            baseImageCache.set(project.gradle.gradleUserHomeDir.resolve("caches/container-base-images"))
            offline.set(project.gradle.startParameter.isOffline)
        }
        val build = project.tasks.register("buildContainerImage", BuildContainerImage::class.java) {
            description = "Writes the container image as a tar, without a Docker daemon."
            imageName.set(settings.imageName.orElse("container-image"))
            tar.set(project.layout.buildDirectory.file("container-image/image.tar"))
        }
        project.tasks.register("pushContainerImage", PushContainerImage::class.java) {
            description = "Pushes the container image with the commit and latest tags."
            imageName.set(settings.imageName)
            repository.set(project.projectDir)
        }
        project.tasks.named("check").configure { dependsOn(build) }
    }

    private fun createJibClasspath(project: Project) = project.configurations.create(JIB) {
        isCanBeConsumed = false
        val catalog = SharedCatalog.of(project)
        project.dependencies.addProvider(name, catalog.findLibrary("jib-core").get())
        project.dependencies.add(name, "org.jetbrains.kotlin:kotlin-stdlib:${SharedCatalog.version(catalog, "kotlin")}")
    }

    private fun problems(
        settings: ContainerImageExtension,
        application: ApplicationConventionsExtension,
        java: JavaVersion,
    ): List<String> {
        val base = settings.baseImage.get()
        val name = settings.imageName.orNull
        val port = settings.port.get()
        return listOfNotNull(
            "Set mainClass in the containerImage block."
                .takeIf { settings.mainClass.orElse(application.mainClass).orNull.isNullOrBlank() },
            "baseImage must be <name>@sha256:<64 hex digits>, but it is '$base'.".takeUnless { pinned.matches(base) },
            "Set baseImage in the containerImage block, because its default runs Java 25 and the module targets Java $java."
                .takeIf { base == TEMURIN && java > JavaVersion.VERSION_25 },
            "imageName must be <registry>/<path> without a tag or digest, but it is '$name'."
                .takeUnless { name == null || registryPath.matches(name) },
            "port must be between 1 and 65535, but it is $port.".takeUnless { port in 1..65535 },
            "jvmFlags has a blank entry.".takeIf { settings.jvmFlags.get().any(String::isBlank) },
            "mergeServiceFiles must stay enabled in applicationConventions, because the image needs every service provider."
                .takeUnless { application.mergeServiceFiles.get() },
        )
    }

    internal companion object {
        const val JIB = "containerImageJib"
        private const val TEMURIN =
            "eclipse-temurin:25-jre-alpine@sha256:69c2a26e9894016e274c880fa542956d005b3755f84db765145185e87405bd89"
        private const val HOST = """[a-zA-Z\d]+(-+[a-zA-Z\d]+)*"""
        private const val REGISTRY = """(?=localhost[:/]|[^/]*[.:])$HOST(\.$HOST)*(:\d+)?/"""
        private const val SEGMENT = """[a-z\d]+(([_.]|__|-+)[a-z\d]+)*"""
        private const val PATH = "$SEGMENT(/$SEGMENT)*"
        private val pinned = Regex("""($REGISTRY)?$PATH(:\w[\w.-]{0,127})?@sha256:[0-9a-f]{64}""")
        private val registryPath = Regex("$REGISTRY$PATH")
    }
}
