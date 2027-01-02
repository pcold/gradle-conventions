package dev.pmcb.conventions

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Classpath
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.work.DisableCachingByDefault
import org.gradle.workers.WorkerExecutor
import javax.inject.Inject

@DisableCachingByDefault(because = "Only the task that writes a tar has an output.")
abstract class ContainerImageTask : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val jar: RegularFileProperty

    @get:Input
    abstract val mainClass: Property<String>

    @get:Input
    abstract val baseImage: Property<String>

    @get:Input
    abstract val imageName: Property<String>

    @get:Input
    abstract val port: Property<Int>

    @get:Input
    abstract val jvmFlags: ListProperty<String>

    @get:Classpath
    abstract val jibClasspath: ConfigurableFileCollection

    @get:Internal
    abstract val baseImageCache: DirectoryProperty

    @get:Internal
    abstract val offline: Property<Boolean>

    @get:Inject
    abstract val workers: WorkerExecutor

    protected fun containerize(destination: ContainerImageParameters.() -> Unit) {
        val task = this
        temporaryDir.deleteRecursively()
        workers.classLoaderIsolation { classpath.from(jibClasspath) }.submit(ContainerImageWork::class.java) {
            jar.set(task.jar)
            mainClass.set(task.mainClass)
            baseImage.set(task.baseImage)
            imageName.set(task.imageName)
            port.set(task.port)
            jvmFlags.set(task.jvmFlags)
            baseImageCache.set(task.baseImageCache)
            applicationCache.set(temporaryDir)
            offline.set(task.offline)
            destination()
        }
    }
}

@CacheableTask
abstract class BuildContainerImage : ContainerImageTask() {
    @get:OutputFile
    abstract val tar: RegularFileProperty

    @TaskAction
    fun build() {
        val file = tar
        containerize { tar.set(file) }
    }
}

@DisableCachingByDefault(because = "It changes a registry, not a file.")
abstract class PushContainerImage : ContainerImageTask() {
    @get:Internal
    abstract val repository: DirectoryProperty

    @TaskAction
    fun push() {
        val directory = repository.get().asFile
        val commit = Git.require(directory, "rev-parse", "HEAD").trim()
        val changes = Git.require(directory, "status", "--porcelain", "--untracked-files=normal").trimEnd()
        if (changes.isNotEmpty()) {
            throw GradleException("Commit or ignore these changes, because the image gets the tag of commit $commit:\n$changes")
        }
        containerize { tags.set(listOf(commit, "latest")) }
    }
}
