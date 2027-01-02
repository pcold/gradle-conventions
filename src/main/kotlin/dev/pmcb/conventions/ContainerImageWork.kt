package dev.pmcb.conventions

import com.google.cloud.tools.jib.api.Containerizer
import com.google.cloud.tools.jib.api.ImageReference
import com.google.cloud.tools.jib.api.Jib
import com.google.cloud.tools.jib.api.LogEvent
import com.google.cloud.tools.jib.api.RegistryImage
import com.google.cloud.tools.jib.api.TarImage
import com.google.cloud.tools.jib.api.buildplan.AbsoluteUnixPath
import com.google.cloud.tools.jib.api.buildplan.FileEntriesLayer
import com.google.cloud.tools.jib.api.buildplan.Port
import com.google.cloud.tools.jib.frontend.CredentialRetrieverFactory
import org.gradle.api.GradleException
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.logging.Logging
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.workers.WorkAction
import org.gradle.workers.WorkParameters
import java.util.zip.ZipFile

interface ContainerImageParameters : WorkParameters {
    val jar: RegularFileProperty
    val mainClass: Property<String>
    val baseImage: Property<String>
    val imageName: Property<String>
    val port: Property<Int>
    val jvmFlags: ListProperty<String>
    val baseImageCache: DirectoryProperty
    val applicationCache: DirectoryProperty
    val offline: Property<Boolean>
    val tar: RegularFileProperty
    val tags: ListProperty<String>
}

abstract class ContainerImageWork : WorkAction<ContainerImageParameters> {
    private val logger = Logging.getLogger(ContainerImageWork::class.java)

    override fun execute() {
        requireMainClass()
        val settings = parameters
        val layer = FileEntriesLayer.builder().addEntry(settings.jar.get().asFile.toPath(), AbsoluteUnixPath.get(JAR)).build()
        val image = Jib.from(registryImage(settings.baseImage.get()))
            .addFileEntriesLayer(layer)
            .setWorkingDirectory(AbsoluteUnixPath.get("/app"))
            .setExposedPorts(Port.tcp(settings.port.get()))
            .setEntrypoint(listOf("java") + settings.jvmFlags.get() + listOf("-cp", JAR, settings.mainClass.get()))
            .containerize(destination())
        if (image.isImagePushed) logger.lifecycle("Pushed ${settings.imageName.get()}@${image.digest}")
    }

    private fun requireMainClass() {
        val name = parameters.mainClass.get()
        val found = ZipFile(parameters.jar.get().asFile).use { it.getEntry("${name.replace('.', '/')}.class") != null }
        if (!found) throw GradleException("The fat JAR has no class $name. Correct mainClass.")
    }

    private fun destination(): Containerizer {
        val tar = parameters.tar.orNull?.asFile?.toPath()
        val name = parameters.imageName.get()
        val target = if (tar == null) Containerizer.to(registryImage(name)) else Containerizer.to(TarImage.at(tar).named(name))
        parameters.tags.get().forEach(target::withAdditionalTag)
        val local = listOfNotNull(parameters.baseImage.get(), name.takeIf { tar == null }).all(localRegistry::containsMatchIn)
        return target
            .setBaseImageLayersCache(parameters.baseImageCache.get().asFile.toPath())
            .setApplicationLayersCache(parameters.applicationCache.get().asFile.toPath())
            .setAllowInsecureRegistries(local)
            .setOfflineMode(parameters.offline.get() && !local)
            .addEventHandler(LogEvent::class.java, ::log)
    }

    private fun registryImage(name: String): RegistryImage {
        val reference = ImageReference.parse(name)
        val credentials = CredentialRetrieverFactory.forImage(reference, ::log)
        return RegistryImage.named(reference)
            .addCredentialRetriever(credentials.dockerConfig())
            .addCredentialRetriever(credentials.wellKnownCredentialHelpers())
            .addCredentialRetriever(credentials.googleApplicationDefaultCredentials())
    }

    private fun log(event: LogEvent) {
        when (event.level) {
            LogEvent.Level.ERROR -> logger.error(event.message)
            LogEvent.Level.WARN -> logger.warn(event.message)
            else -> logger.info(event.message)
        }
    }

    private companion object {
        const val JAR = "/app/app.jar"
        val localRegistry = Regex("""^(localhost|127\.0\.0\.1)(:\d+)?/""")
    }
}
