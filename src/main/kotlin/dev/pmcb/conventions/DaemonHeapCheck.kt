package dev.pmcb.conventions

import com.sun.management.HotSpotDiagnosticMXBean
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.UntrackedTask
import java.lang.management.ManagementFactory
import java.util.Properties

object DaemonHeapCheck {
    private const val TASK = "checkDaemonHeap"
    private const val FLOORS = "conventions.daemonHeapFloors"

    fun require(project: Project, extension: KotlinJvmExtension) {
        val enabled = extension.daemonHeapCheckEnabled
        moduleFloors(project.rootProject).addAll(
            enabled.zip(extension.daemonHeapFloor) { on, floor -> if (on) listOf(floor) else emptyList() },
        )
        project.tasks.named("check").configure {
            dependsOn(enabled.map { if (it) listOf(":$TASK") else emptyList() })
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun moduleFloors(root: Project): ListProperty<String> {
        val extra = root.extensions.extraProperties
        if (!extra.has(FLOORS)) {
            val floors = root.objects.listProperty(String::class.java)
            extra.set(FLOORS, floors)
            root.tasks.register(TASK, DaemonHeapTask::class.java) {
                group = "verification"
                propertiesFile.set(root.layout.projectDirectory.file("gradle.properties"))
                moduleFloors.set(floors)
                effectiveFloor.set(root.providers.gradleProperty("daemonHeapFloor"))
            }
        }
        return extra.get(FLOORS) as ListProperty<String>
    }
}

@UntrackedTask(because = "It reads the heap of the running Gradle daemon, which Gradle does not track.")
abstract class DaemonHeapTask : DefaultTask() {
    @get:Internal abstract val propertiesFile: RegularFileProperty
    @get:Input abstract val moduleFloors: ListProperty<String>
    @get:Input @get:Optional abstract val effectiveFloor: Property<String>

    @TaskAction
    fun checkHeap() {
        val fallback = moduleFloors.get().maxOfOrNull(::floorMib) ?: return
        val properties = Properties()
        propertiesFile.get().asFile.takeIf { it.isFile }?.inputStream()?.use(properties::load)
        val checkedInFloor = properties.getProperty("daemonHeapFloor")?.let(::floorMib) ?: fallback
        val runningFloor = effectiveFloor.orNull?.let(::floorMib) ?: checkedInFloor
        val configured = maximumHeap.findAll(properties.getProperty("org.gradle.jvmargs").orEmpty()).lastOrNull()?.let(::mib)
        val running = ManagementFactory.getPlatformMXBean(HotSpotDiagnosticMXBean::class.java)
            .getVMOption("MaxHeapSize").value.toLong() / BYTES_PER_MIB
        val problems = listOfNotNull(
            "The root gradle.properties does not set -Xmx in org.gradle.jvmargs; the floor is $checkedInFloor MiB."
                .takeIf { configured == null },
            "The root gradle.properties sets -Xmx to $configured MiB, below the floor of $checkedInFloor MiB."
                .takeIf { configured != null && configured < checkedInFloor },
            ("The running Gradle daemon has a maximum heap of $running MiB, below the floor of $runningFloor MiB. " +
                "Check org.gradle.jvmargs in the Gradle user home and on the command line.")
                .takeIf { running < runningFloor },
        )
        if (problems.isNotEmpty()) throw GradleException(problems.joinToString("\n"))
    }

    private fun floorMib(value: String): Long = size.matchEntire(value.trim())?.let(::mib)
        ?: throw GradleException("daemonHeapFloor must be a size such as 2g or 2048m, but it is '$value'.")

    private fun mib(match: MatchResult): Long {
        val (number, unit) = match.destructured
        val shift = when (unit.lowercase()) {
            "t" -> 40
            "g" -> 30
            "m" -> 20
            "k" -> 10
            else -> 0
        }
        return (number.toLong() shl shift) / BYTES_PER_MIB
    }

    private companion object {
        const val BYTES_PER_MIB = 1L shl 20
        val size = Regex("""(\d+)([kmgtKMGT])""")
        val maximumHeap = Regex("""(?<![^\s"'])-Xmx(\d+)([kmgtKMGT]?)(?![^\s"'])""")
    }
}
