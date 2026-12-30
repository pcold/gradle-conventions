package conventions.harness

import conventions.ProducerCheckout
import java.nio.file.Files
import java.nio.file.Path

object PinnedCheckout {
    const val VERSION = "0.1.0"

    val path: Path by lazy {
        val root = Files.createTempDirectory("pinned")
        Runtime.getRuntime().addShutdownHook(Thread { root.toFile().deleteRecursively() })
        val producers = ProducerCheckout(root)
        producers.clone(producers.tagged(VERSION), VERSION, root.resolve("gradle-conventions"))
    }
}
