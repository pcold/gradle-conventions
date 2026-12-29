package conventions.harness

import conventions.ProducerCheckout
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.writeText

object PinnedCheckout {
    const val VERSION = "0.1.0"

    val path: Path by lazy {
        val root = Files.createTempDirectory("pinned")
        Runtime.getRuntime().addShutdownHook(Thread { root.toFile().deleteRecursively() })
        val producers = ProducerCheckout(root)
        producers.clone(producers.tagged(VERSION), VERSION, root.resolve("gradle-conventions")).also { compile(it, root) }
    }

    private fun compile(checkout: Path, root: Path) {
        val consumer = root.resolve("consumer").createDirectories()
        consumer.resolve("gradle.properties").writeText("conventions.version=$VERSION\n")
        consumer.resolve("settings.gradle.kts").writeText("pluginManagement { includeBuild(\"$checkout\") }\n")
        consumer.resolve("build.gradle.kts").writeText("plugins { id(\"conventions.placeholder\") version \"$VERSION\" }\n")
        ConsumerBuild(consumer, buildCache = true).succeeds("help")
    }
}
